package io.forgewatch.api;

import jakarta.validation.constraints.*;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.OffsetDateTime;
import java.util.*;

@Service
@Profile("api")
class OperationsService {
    enum AlertScope { ACTIVE, RESOLVED, ALL }
    enum Severity { WARNING, CRITICAL }
    record Alert(UUID id, String equipmentId, String equipmentName, String rule, Severity severity, String detail,
                 OffsetDateTime openedAt, OffsetDateTime updatedAt, OffsetDateTime acknowledgedAt, String acknowledgedBy,
                 OffsetDateTime resolvedAt, String resolvedBy, OffsetDateTime clearedAt) {}
    record AlertAudit(String action, String actor, OffsetDateTime occurredAt) {}
    record Counts(long total, long operational, long warning, long critical, long maintenance, long offline) {}
    record Overview(Counts equipment, long activeAlerts, long criticalAlerts, long openOrders, long overdueOrders,
                    List<Alert> recentAlerts) {}
    record ServiceRecord(UUID id, String title, String priority, OffsetDateTime completedAt) {}
    record RuleInput(@NotNull @DecimalMin("-59") @DecimalMax("399") Double tempWarning,
                     @NotNull @DecimalMin("-58") @DecimalMax("400") Double tempCritical,
                     @NotNull @DecimalMin("0.1") @DecimalMax("99") Double vibrationWarning,
                     @NotNull @DecimalMin("0.2") @DecimalMax("100") Double vibrationCritical,
                     @NotNull @DecimalMin("0") @DecimalMax("100") Double minUtilisation,
                     @NotNull @Min(15) @Max(86400) Integer staleSeconds) {}
    record RuleSetting(EquipmentCatalog.MachineType machineType, double tempWarning, double tempCritical,
                       double vibrationWarning, double vibrationCritical, double minUtilisation, int staleSeconds) {}

    private static final String ALERT_COLUMNS = """
        a.id,a.equipment_id as "equipmentId",e.name as "equipmentName",a.rule,a.severity,a.detail,
        a.opened_at,a.updated_at,a.acknowledged_at,a.acknowledged_by,a.resolved_at,a.resolved_by,a.cleared_at
        """;
    private final JdbcClient db;

    OperationsService(JdbcClient db) {
        this.db = db;
    }

    Overview overview() {
        Counts counts = db.sql("""
            select count(*) as total,
              count(*) filter (where not service_mode and condition='OPERATIONAL') as operational,
              count(*) filter (where not service_mode and condition='WARNING') as warning,
              count(*) filter (where not service_mode and condition='CRITICAL') as critical,
              count(*) filter (where service_mode) as maintenance,
              count(*) filter (where not service_mode and condition='OFFLINE') as offline
            from equipment
            """).query(Counts.class).single();
        long alerts = db.sql("select count(*) from alert where resolved_at is null").query(Long.class).single();
        long critical = db.sql("select count(*) from alert where resolved_at is null and severity='CRITICAL'").query(Long.class).single();
        long orders = db.sql("select count(*) from work_order where status not in ('COMPLETED','CANCELLED')").query(Long.class).single();
        long overdue = db.sql("select count(*) from work_order where status not in ('COMPLETED','CANCELLED') and due_at<now()")
                .query(Long.class).single();
        return new Overview(counts, alerts, critical, orders, overdue, listAlerts(AlertScope.ACTIVE, null, null, 0, 5).items());
    }

    ApiPage<Alert> listAlerts(AlertScope scope, String equipmentId, Severity severity, int page, int size) {
        String where = switch (scope) {
            case ACTIVE -> " where a.resolved_at is null";
            case RESOLVED -> " where a.resolved_at is not null";
            case ALL -> " where true";
        };
        Map<String, Object> parameters = new HashMap<>();
        if (equipmentId != null) {
            where += " and a.equipment_id=:equipment";
            parameters.put("equipment", equipmentId);
        }
        if (severity != null) {
            where += " and a.severity=:severity";
            parameters.put("severity", severity.name());
        }
        long count = db.sql("select count(*) from alert a" + where).params(parameters).query(Long.class).single();
        List<Alert> items = db.sql("select " + ALERT_COLUMNS + " from alert a join equipment e on e.id=a.equipment_id"
                + where + " order by a.opened_at desc,a.id limit :size offset :offset")
                .params(parameters).param("size", size).param("offset", (long) page * size).query(Alert.class).list();
        return new ApiPage<>(items, page, size, count);
    }

    @Transactional
    public Alert changeAlert(UUID id, boolean resolve, String actor) {
        Alert current = alert(id, true);
        if (current.resolvedAt() != null || (!resolve && current.acknowledgedAt() != null)) return current;
        if (resolve && current.clearedAt() == null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "The underlying condition is still active");
        }
        db.sql(resolve
                ? "update alert set resolved_at=now(),resolved_by=:actor,updated_at=now() where id=:id"
                : "update alert set acknowledged_at=now(),acknowledged_by=:actor,updated_at=now() where id=:id")
                .param("id", id).param("actor", actor).update();
        db.sql("insert into alert_audit(alert_id,action,actor) values (:id,:action,:actor)")
                .param("id", id).param("action", resolve ? "RESOLVED" : "ACKNOWLEDGED").param("actor", actor).update();
        return alert(id, false);
    }

    List<AlertAudit> alertHistory(UUID id) {
        alert(id, false);
        return db.sql("select action,actor,occurred_at from alert_audit where alert_id=:id order by id")
                .param("id", id).query(AlertAudit.class).list();
    }

    Alert alert(UUID id, boolean lock) {
        return db.sql("select " + ALERT_COLUMNS + " from alert a join equipment e on e.id=a.equipment_id where a.id=:id"
                        + (lock ? " for update of a" : ""))
                .param("id", id).query(Alert.class).optional()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Alert was not found"));
    }

    List<ServiceRecord> maintenanceHistory(String id) {
        return db.sql("""
            select id,title,priority,updated_at as "completedAt" from work_order
            where equipment_id=:id and status='COMPLETED' order by updated_at desc,id limit 100
            """).param("id", id).query(ServiceRecord.class).list();
    }

    List<RuleSetting> settings() {
        return db.sql("select * from thresholds order by machine_type").query(RuleSetting.class).list();
    }

    RuleSetting configure(EquipmentCatalog.MachineType type, RuleInput input) {
        if (input.tempWarning() >= input.tempCritical() || input.vibrationWarning() >= input.vibrationCritical()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Critical thresholds must exceed warning thresholds");
        }
        return db.sql("""
            update thresholds set temp_warning=:tw,temp_critical=:tc,vibration_warning=:vw,vibration_critical=:vc,
              min_utilisation=:util,stale_seconds=:stale where machine_type=:type returning *
            """).param("tw", input.tempWarning()).param("tc", input.tempCritical()).param("vw", input.vibrationWarning())
                .param("vc", input.vibrationCritical()).param("util", input.minUtilisation()).param("stale", input.staleSeconds())
                .param("type", type.name()).query(RuleSetting.class).single();
    }
}
