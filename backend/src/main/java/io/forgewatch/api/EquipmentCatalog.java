package io.forgewatch.api;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.validation.constraints.*;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.server.ResponseStatusException;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.*;

@Service
@Profile("api")
class EquipmentCatalog {
    enum MachineType { CNC, PRESS, PUMP, CONVEYOR, ROBOT }
    enum Status { OPERATIONAL, WARNING, CRITICAL, MAINTENANCE, OFFLINE }
    enum Sort { NAME, LINE, RECENT }
    record Metadata(String id, String name, MachineType machineType, String productionLine, String location,
                    LocalDate installedOn, boolean serviceMode, long revision) {}
    record Machine(Metadata metadata, Status status, OffsetDateTime lastEventAt, Double temperature,
                   Double vibration, Double utilisation, Double operatingHours, Integer rpm, Boolean synthetic) {}
    record Sample(OffsetDateTime timestamp, double temperature, double vibration, double utilisation,
                  double operatingHours, Integer rpm, boolean synthetic) {}
    record EquipmentInput(
            @NotBlank @Pattern(regexp = "[A-Z0-9][A-Z0-9-]{1,39}") String id,
            @NotBlank @Size(max = 100) String name,
            @NotNull MachineType machineType,
            @NotBlank @Size(max = 80) String productionLine,
            @NotBlank @Size(max = 120) String location,
            @NotNull @PastOrPresent LocalDate installedOn,
            Boolean serviceMode, @PositiveOrZero Long revision) {}

    private static final String STATUS = "case when e.service_mode then 'MAINTENANCE' else e.condition end";
    private static final String LIVE = """
        select e.*, %s as status,x.temperature,x.vibration,x.utilisation,x.operating_hours,x.rpm,x.synthetic
        from equipment e left join telemetry x on x.event_id=e.last_event_id
        """.formatted(STATUS);
    private final JdbcClient db;
    private final StringRedisTemplate redis;
    private final ObjectMapper json;
    private final MeterRegistry metrics;

    EquipmentCatalog(JdbcClient db, StringRedisTemplate redis, ObjectMapper json, MeterRegistry metrics) {
        this.db = db;
        this.redis = redis;
        this.json = json;
        this.metrics = metrics;
    }

    ApiPage<Machine> list(String search, MachineType type, String line, Status status, Sort sort, int page, int size) {
        var where = new StringBuilder(" where true");
        var parameters = new HashMap<String, Object>();
        if (search != null && !search.isBlank()) {
            where.append(" and (strpos(lower(e.name), :search)>0 or strpos(lower(e.id), :search)>0 or strpos(lower(e.location), :search)>0)");
            parameters.put("search", search.strip().toLowerCase(Locale.ROOT));
        }
        if (type != null) {
            where.append(" and e.machine_type=:type");
            parameters.put("type", type.name());
        }
        if (line != null && !line.isBlank()) {
            where.append(" and e.production_line=:line");
            parameters.put("line", line);
        }
        if (status != null) {
            where.append(" and (").append(STATUS).append(")=:status");
            parameters.put("status", status.name());
        }
        long total = db.sql("select count(*) from equipment e" + where).params(parameters).query(Long.class).single();
        String order = switch (sort) {
            case NAME -> "lower(e.name),e.id";
            case LINE -> "e.production_line,lower(e.name),e.id";
            case RECENT -> "e.last_event_at desc nulls last,e.id";
        };
        List<Machine> machines = db.sql(LIVE + where + " order by " + order + " limit :limit offset :offset")
                .params(parameters).param("limit", size).param("offset", (long) page * size)
                .query((rs, row) -> live(rs, metadata(rs))).list();
        return new ApiPage<>(machines, page, size, total);
    }

    Machine detail(String id) {
        return db.sql(LIVE + " where e.id=:id").param("id", id).query((rs, row) ->
                live(rs, cachedMetadata(rs))).optional().orElseThrow(() -> missing(id));
    }

    List<Sample> samples(String id, OffsetDateTime from, OffsetDateTime to, int limit) {
        if (!from.isBefore(to)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "from must precede to");
        requireEquipment(id);
        return db.sql("""
            select event_at,temperature,vibration,utilisation,operating_hours,rpm,synthetic from (
                select event_at,event_id,temperature,vibration,utilisation,operating_hours,rpm,synthetic
                from telemetry where equipment_id=:id and event_at>=:from and event_at<=:to
                order by event_at desc,event_id desc limit :limit
            ) samples order by event_at,event_id
            """).param("id", id).param("from", from).param("to", to).param("limit", limit)
                .query((rs, row) -> new Sample(rs.getObject("event_at", OffsetDateTime.class), rs.getDouble("temperature"),
                        rs.getDouble("vibration"), rs.getDouble("utilisation"), rs.getDouble("operating_hours"),
                        rs.getObject("rpm", Integer.class), rs.getBoolean("synthetic"))).list();
    }

    List<Sample> averagedSamples(String id, OffsetDateTime from, OffsetDateTime to, int limit) {
        Duration span = Duration.between(from, to);
        if (span.isNegative() || span.isZero() || span.compareTo(Duration.ofDays(1)) > 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Averaged telemetry requires a positive range of up to 24 hours");
        }
        requireEquipment(id);
        double width = Math.max(1, Math.ceil(span.toMillis() / (1000.0 * limit)));
        return db.sql("""
            select date_bin(make_interval(secs => :width), event_at, :from) as event_at,
                avg(temperature) as temperature, avg(vibration) as vibration, avg(utilisation) as utilisation,
                max(operating_hours) as operating_hours, round(avg(rpm))::int as rpm, bool_or(synthetic) as synthetic
            from telemetry where equipment_id=:id and event_at>=:from and event_at<:to
            group by 1 order by 1 limit :limit
            """).param("id", id).param("from", from).param("to", to).param("width", width).param("limit", limit)
                .query((rs, row) -> new Sample(rs.getObject("event_at", OffsetDateTime.class), rs.getDouble("temperature"),
                        rs.getDouble("vibration"), rs.getDouble("utilisation"), rs.getDouble("operating_hours"),
                        rs.getObject("rpm", Integer.class), rs.getBoolean("synthetic"))).list();
    }

    @Transactional
    public void create(EquipmentInput input) {
        bind("""
            insert into equipment(id,name,machine_type,production_line,location,installed_on,service_mode)
            values (:id,:name,:type,:line,:location,:installed,:service)
            """, input).update();
    }

    @Transactional
    public void update(String id, EquipmentInput input) {
        if (!id.equals(input.id()) || input.revision() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Matching machine ID and revision required");
        }
        int changed = bind("""
            update equipment set name=:name,machine_type=:type,production_line=:line,location=:location,
               installed_on=:installed,service_mode=:service,revision=revision+1 where id=:id and revision=:revision
            """, input).param("revision", input.revision()).update();
        if (changed == 0) {
            requireEquipment(id);
            throw new org.springframework.dao.OptimisticLockingFailureException("Stale equipment revision");
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                try {
                    redis.delete(key(id, input.revision()));
                } catch (DataAccessException failure) {
                    count("error");
                }
            }
        });
    }

    void requireEquipment(String id) {
        if (db.sql("select id from equipment where id=:id").param("id", id).query(String.class).optional().isEmpty()) {
            throw missing(id);
        }
    }

    private JdbcClient.StatementSpec bind(String statement, EquipmentInput input) {
        return db.sql(statement).param("id", input.id()).param("name", input.name().strip())
                .param("type", input.machineType().name()).param("line", input.productionLine().strip())
                .param("location", input.location().strip()).param("installed", input.installedOn())
                .param("service", Boolean.TRUE.equals(input.serviceMode()));
    }

    private static ResponseStatusException missing(String id) {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "Equipment was not found");
    }

    private Metadata cachedMetadata(ResultSet rs) throws SQLException {
        String key = key(rs.getString("id"), rs.getLong("revision"));
        try {
            String cached = redis.opsForValue().get(key);
            if (cached != null) {
                Metadata result = json.readValue(cached, Metadata.class);
                count("hit");
                return result;
            }
        } catch (DataAccessException | JacksonException failure) {
            count("error");
            return metadata(rs);
        }
        count("miss");
        Metadata result = metadata(rs);
        try {
            redis.opsForValue().set(key, json.writeValueAsString(result), Duration.ofMinutes(5));
        } catch (DataAccessException | JacksonException failure) {
            count("error");
        }
        return result;
    }

    private void count(String result) {
        metrics.counter("forgewatch.cache.requests", "result", result).increment();
    }

    private static String key(String id, long revision) {
        return "forgewatch:equipment:" + id + ":" + revision;
    }

    private static Metadata metadata(ResultSet rs) throws SQLException {
        return new Metadata(rs.getString("id"), rs.getString("name"), MachineType.valueOf(rs.getString("machine_type")),
                rs.getString("production_line"), rs.getString("location"), rs.getObject("installed_on", LocalDate.class),
                rs.getBoolean("service_mode"), rs.getLong("revision"));
    }

    private static Machine live(ResultSet rs, Metadata metadata) throws SQLException {
        return new Machine(metadata, Status.valueOf(rs.getString("status")), rs.getObject("last_event_at", OffsetDateTime.class),
                rs.getObject("temperature", Double.class), rs.getObject("vibration", Double.class),
                rs.getObject("utilisation", Double.class), rs.getObject("operating_hours", Double.class),
                rs.getObject("rpm", Integer.class), rs.getObject("synthetic", Boolean.class));
    }
}
