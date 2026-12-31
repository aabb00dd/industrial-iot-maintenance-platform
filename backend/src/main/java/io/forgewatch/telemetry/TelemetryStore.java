package io.forgewatch.telemetry;

import io.forgewatch.telemetry.ConditionRules.Finding;
import io.forgewatch.telemetry.ConditionRules.Limits;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
@Profile("processor")
class TelemetryStore {
    private final JdbcClient db;

    TelemetryStore(JdbcClient db) {
        this.db = db;
    }

    record Machine(boolean serviceMode, Instant last, UUID lastId, Limits limits) {}
    record Result(String outcome, int alerts) {}

    @Transactional
    public Result ingest(TelemetryEvent event) {
        Machine machine = machine(event.machineId());
        Instant eventTime = event.timestamp().truncatedTo(ChronoUnit.MICROS);
        int inserted = db.sql("""
            insert into telemetry (event_id,equipment_id,event_at,temperature,vibration,utilisation,operating_hours,rpm,synthetic)
            values (:event,:id,:time,:temperature,:vibration,:utilisation,:hours,:rpm,:synthetic)
            on conflict (event_id) do nothing
            """).param("event", event.eventId()).param("id", event.machineId()).param("time", time(eventTime))
                .param("temperature", event.temperature()).param("vibration", event.vibration())
                .param("utilisation", event.utilisation()).param("hours", event.operatingHours())
                .param("rpm", event.rpm()).param("synthetic", event.synthetic()).update();
        if (inserted == 0) return new Result("duplicate", 0);
        if (machine.last() != null && (eventTime.isBefore(machine.last())
                || (eventTime.equals(machine.last()) && event.eventId().compareTo(machine.lastId()) <= 0))) {
            return new Result("delayed", 0);
        }

        // A replayed backlog can advance the watermark without making an offline machine appear live.
        boolean stale = eventTime.isBefore(Instant.now().minusSeconds(machine.limits().staleSeconds()));
        Map<String, Finding> findings = machine.serviceMode() ? Map.of()
                : stale ? missing() : ConditionRules.evaluate(event, machine.limits(), recentVibration(event.machineId(), eventTime));
        String status = stale ? "OFFLINE" : findings.isEmpty() ? "OPERATIONAL"
                : findings.values().stream().anyMatch(f -> f.severity().equals("CRITICAL")) ? "CRITICAL" : "WARNING";
        db.sql("update equipment set condition=:status,last_event_at=:time,last_event_id=:event where id=:id")
                .param("status", status).param("time", time(eventTime)).param("event", event.eventId())
                .param("id", event.machineId()).update();
        return new Result("processed", reconcileAlerts(event.machineId(), findings));
    }

    List<String> staleCandidates() {
        return db.sql("""
            select e.id from equipment e join thresholds t using(machine_type)
            where not e.service_mode and e.condition <> 'OFFLINE'
              and coalesce(e.last_event_at,e.registered_at) < now() - make_interval(secs => t.stale_seconds)
            union all
            select e.id from equipment e join thresholds t using(machine_type)
            where not e.service_mode and e.condition = 'OFFLINE' and e.last_event_at is null
              and e.registered_at < now() - make_interval(secs => t.stale_seconds)
              and not exists(select 1 from alert a where a.equipment_id=e.id and a.rule='MISSING_TELEMETRY' and a.resolved_at is null)
            """).query(String.class).list();
    }

    @Transactional
    public int checkStaleness(String id) {
        Machine machine = machine(id);
        if (machine.serviceMode() || (machine.last() != null
                && machine.last().plusSeconds(machine.limits().staleSeconds()).isAfter(Instant.now()))) return 0;
        db.sql("update equipment set condition='OFFLINE' where id=:id").param("id", id).update();
        return reconcileAlerts(id, missing());
    }

    private Machine machine(String id) {
        return db.sql("""
            select e.service_mode,e.last_event_at,e.last_event_id,t.*
            from equipment e join thresholds t using(machine_type) where e.id=:id for update of e
            """).param("id", id).query((rs, row) -> {
            OffsetDateTime last = rs.getObject("last_event_at", OffsetDateTime.class);
            return new Machine(rs.getBoolean("service_mode"), last == null ? null : last.toInstant(),
                    rs.getObject("last_event_id", UUID.class),
                    new Limits(rs.getDouble("temp_warning"), rs.getDouble("temp_critical"),
                            rs.getDouble("vibration_warning"), rs.getDouble("vibration_critical"),
                            rs.getDouble("min_utilisation"), rs.getInt("stale_seconds")));
        }).optional().orElseThrow(() -> new InvalidTelemetry("Unregistered machine"));
    }

    private List<Double> recentVibration(String id, Instant time) {
        return db.sql("""
            select vibration from telemetry where equipment_id=:id and event_at<:time
              and event_at>=:since order by event_at desc,event_id desc limit 3
            """).param("id", id).param("time", time(time)).param("since", time(time.minusSeconds(90)))
                .query(Double.class).list();
    }

    private int reconcileAlerts(String id, Map<String, Finding> findings) {
        var open = db.sql("select id,rule,severity,cleared_at from alert where equipment_id=:id and resolved_at is null for update")
                .param("id", id).query((rs, row) -> new OpenAlert(rs.getObject("id", UUID.class), rs.getString("rule"),
                        rs.getString("severity"), rs.getObject("cleared_at") != null)).list();
        for (OpenAlert alert : open) {
            Finding finding = findings.get(alert.rule());
            if (finding == null && !alert.cleared()) {
                db.sql("update alert set cleared_at=now(),updated_at=now() where id=:id").param("id", alert.id()).update();
                audit(alert.id(), "CONDITION_CLEARED");
            } else if (finding != null && (alert.cleared() || !alert.severity().equals(finding.severity()))) {
                db.sql("update alert set severity=:severity,detail=:detail,cleared_at=null,updated_at=now() where id=:id")
                        .param("id", alert.id()).param("severity", finding.severity()).param("detail", finding.detail()).update();
                audit(alert.id(), alert.cleared() ? "CONDITION_RETURNED" : "SEVERITY_CHANGED");
            }
        }
        int created = 0;
        for (var entry : findings.entrySet()) {
            if (open.stream().anyMatch(alert -> alert.rule().equals(entry.getKey()))) continue;
            UUID incident = UUID.randomUUID();
            db.sql("""
                insert into alert (id,equipment_id,rule,severity,detail,opened_at,updated_at)
                values (:alert,:equipment,:rule,:severity,:detail,now(),now())
                """).param("alert", incident).param("equipment", id).param("rule", entry.getKey())
                    .param("severity", entry.getValue().severity()).param("detail", entry.getValue().detail()).update();
            audit(incident, "OPENED");
            created++;
        }
        return created;
    }

    private void audit(UUID id, String action) {
        db.sql("insert into alert_audit(alert_id,action,actor) values (:id,:action,'condition-monitor')")
                .param("id", id).param("action", action).update();
    }

    private record OpenAlert(UUID id, String rule, String severity, boolean cleared) {}

    private static Map<String, Finding> missing() {
        return Map.of("MISSING_TELEMETRY", new Finding("CRITICAL", "No telemetry received within the configured interval"));
    }

    private static OffsetDateTime time(Instant instant) {
        return instant.atOffset(ZoneOffset.UTC);
    }
}
