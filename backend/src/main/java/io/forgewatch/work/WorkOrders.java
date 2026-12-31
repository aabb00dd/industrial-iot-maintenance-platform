package io.forgewatch.work;

import io.forgewatch.api.ApiPage;
import jakarta.persistence.EntityManager;
import jakarta.validation.constraints.*;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.*;

@Service
@Profile("api")
class WorkOrders {
    record Actor(String handle, String subject, boolean admin) {}
    record Create(@NotBlank @Size(max = 40) String equipmentId, UUID alertId,
                  @NotBlank @Size(max = 140) String title, @NotBlank @Size(max = 3000) String description,
                  @NotNull WorkOrder.Priority priority, @Size(max = 100) String technician, @Size(max = 100) String supportTechnician,
                  Instant scheduledFor, Instant dueAt) {}
    record Update(@NotNull @PositiveOrZero Long version, @NotNull WorkOrder.Status status,
                  @Size(max = 100) String technician, @Size(max = 100) String supportTechnician, Instant scheduledFor, Instant dueAt,
                  @NotNull WorkOrder.Priority priority, @Size(max = 2200) String note) {}
    record View(UUID id, String equipmentId, String equipmentName, UUID alertId, String title, String description,
                WorkOrder.Priority priority, WorkOrder.Status status, String technician, String supportTechnician, OffsetDateTime scheduledFor,
                OffsetDateTime dueAt, OffsetDateTime createdAt, OffsetDateTime updatedAt, long version) {}
    record Audit(String action, String actor, String note, OffsetDateTime occurredAt) {}

    private static final String COLUMNS = """
        w.id,w.equipment_id as "equipmentId",e.name as "equipmentName",w.alert_id,w.title,w.description,
        w.priority,w.status,w.technician,w.support_technician,w.scheduled_for,w.due_at,w.created_at,w.updated_at,w.version
        """;
    private final EntityManager em;
    private final JdbcClient db;
    private final TechnicianDirectory directory;

    WorkOrders(EntityManager em, JdbcClient db, TechnicianDirectory directory) {
        this.em = em;
        this.db = db;
        this.directory = directory;
    }

    ApiPage<View> list(Actor actor, WorkOrder.Status status, String equipmentId,
                       OffsetDateTime from, OffsetDateTime to, int page, int size) {
        var where = new StringBuilder(" where true");
        var parameters = new HashMap<String, Object>();
        if (!actor.admin()) {
            where.append(" and (w.technician_subject=:actor or w.support_subject=:actor)");
            parameters.put("actor", actor.subject());
        }
        if (status != null) {
            where.append(" and w.status=:status");
            parameters.put("status", status.name());
        }
        if (equipmentId != null) {
            where.append(" and w.equipment_id=:equipment");
            parameters.put("equipment", equipmentId);
        }
        if (from != null) {
            where.append(" and w.scheduled_for>=:from");
            parameters.put("from", from);
        }
        if (to != null) {
            where.append(" and w.scheduled_for<:to");
            parameters.put("to", to);
        }
        long count = db.sql("select count(*) from work_order w" + where).params(parameters).query(Long.class).single();
        String order = from != null || to != null ? "w.scheduled_for,w.id" : "w.created_at desc,w.id";
        List<View> rows = db.sql("select " + COLUMNS + " from work_order w join equipment e on e.id=w.equipment_id"
                        + where + " order by " + order + " limit :size offset :offset")
                .params(parameters).param("size", size).param("offset", (long) page * size).query(View.class).list();
        return new ApiPage<>(rows, page, size, count);
    }

    View get(UUID id, Actor actor) {
        String access = actor.admin() ? "" : " and (w.technician_subject=:actor or w.support_subject=:actor)";
        var query = db.sql("select " + COLUMNS + " from work_order w join equipment e on e.id=w.equipment_id where w.id=:id" + access)
                .param("id", id);
        if (!actor.admin()) query.param("actor", actor.subject());
        return query.query(View.class).optional().orElseThrow(WorkOrders::notFound);
    }

    @Transactional
    public View create(Create request, Actor actor) {
        String technician = normalise(request.technician());
        String support = normalise(request.supportTechnician());
        String primarySubject = null;
        String supportSubject = null;
        if (!actor.admin()) {
            if (support != null || (technician != null && !technician.equals(actor.handle()))) {
                throw new AccessDeniedException("Assignment denied");
            }
            technician = actor.handle();
            primarySubject = actor.subject();
        } else {
            if (technician != null) primarySubject = directory.technicianSubject(technician);
            if (support != null) supportSubject = directory.technicianSubject(support);
        }
        validateAssignment(technician, support);
        validateSchedule(technician, request.scheduledFor(), request.dueAt(), request.scheduledFor() != null);
        requireEquipmentAndAlert(request.equipmentId(), request.alertId());
        var order = new WorkOrder(request.equipmentId(), request.alertId(), request.title().strip(),
                request.description().strip(), request.priority());
        order.technician = technician;
        order.supportTechnician = support;
        order.technicianSubject = primarySubject;
        order.supportSubject = supportSubject;
        order.scheduledFor = request.scheduledFor();
        order.dueAt = request.dueAt();
        if (order.scheduledFor != null) order.status = WorkOrder.Status.SCHEDULED;
        em.persist(order);
        em.flush();
        audit(order.id, "CREATED", actor, summary(order));
        return get(order.id, actor);
    }

    @Transactional
    public View update(UUID id, Update request, Actor actor) {
        WorkOrder order = Optional.ofNullable(em.find(WorkOrder.class, id)).orElseThrow(WorkOrders::notFound);
        requireAccess(actor, order.technicianSubject, order.supportSubject);
        if (order.version != request.version()) {
            throw new org.springframework.dao.OptimisticLockingFailureException("Stale work order version");
        }
        if (!order.status.allows(request.status())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "That work order status transition is not allowed");
        }
        String technician = normalise(request.technician());
        String support = normalise(request.supportTechnician());
        if (!actor.admin() && (!Objects.equals(technician, order.technician)
                || !Objects.equals(support, order.supportTechnician) || request.priority() != order.priority)) {
            throw new AccessDeniedException("Assignment and priority require administrator access");
        }
        if (actor.admin() && !Objects.equals(technician, order.technician)) {
            order.technicianSubject = technician == null ? null : directory.technicianSubject(technician);
        }
        if (actor.admin() && !Objects.equals(support, order.supportTechnician)) {
            order.supportSubject = support == null ? null : directory.technicianSubject(support);
        }
        validateAssignment(technician, support);
        validateSchedule(technician, request.scheduledFor(), request.dueAt(),
                EnumSet.of(WorkOrder.Status.SCHEDULED, WorkOrder.Status.IN_PROGRESS, WorkOrder.Status.COMPLETED)
                        .contains(request.status()));
        String note = normalise(request.note());
        if (request.status() == WorkOrder.Status.COMPLETED && note == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Add service notes before completing this order");
        }
        String before = summary(order);
        WorkOrder.Status old = order.status;
        order.status = request.status();
        order.technician = technician;
        order.supportTechnician = support;
        order.scheduledFor = request.scheduledFor();
        order.dueAt = request.dueAt();
        order.priority = request.priority();
        order.updatedAt = Instant.now();
        em.flush();
        String after = summary(order);
        String change = before.equals(after) ? after : before + "\nUpdated to " + after;
        audit(id, old == order.status ? "UPDATED" : "STATUS_CHANGED", actor,
                note == null ? change : change + "\nService notes\n" + note);
        return get(id, actor);
    }

    List<Audit> history(UUID id, Actor actor) {
        get(id, actor);
        return db.sql("select action,actor,note,occurred_at from work_order_audit where work_order_id=:id order by id")
                .param("id", id).query(Audit.class).list();
    }

    private void requireEquipmentAndAlert(String equipment, UUID alert) {
        if (db.sql("select id from equipment where id=:id").param("id", equipment).query(String.class).optional().isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Equipment was not found");
        }
        if (alert != null && db.sql("select id from alert where id=:alert and equipment_id=:id")
                .param("alert", alert).param("id", equipment).query(UUID.class).optional().isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Alert must belong to this equipment");
        }
    }

    private static void validateAssignment(String technician, String support) {
        if (support != null && (technician == null || support.equals(technician))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Support requires a different primary technician");
        }
    }

    private static void validateSchedule(String technician, Instant scheduled, Instant due, boolean required) {
        if (required && (technician == null || scheduled == null)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Scheduling requires a technician and a scheduled time");
        }
        if (due != null && scheduled != null && due.isBefore(scheduled)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Deadline must follow the scheduled time");
        }
    }

    private void audit(UUID id, String action, Actor actor, String note) {
        db.sql("insert into work_order_audit(work_order_id,action,actor,note) values (:id,:action,:actor,:note)")
                .param("id", id).param("action", action).param("actor", actor.handle()).param("note", note).update();
    }

    private static String summary(WorkOrder order) {
        return "Status " + order.status + " · " + order.priority + " · Technician "
                + Objects.toString(order.technician, "unassigned") + " · Support "
                + Objects.toString(order.supportTechnician, "none") + " · Scheduled "
                + Objects.toString(order.scheduledFor, "none") + " · Deadline " + Objects.toString(order.dueAt, "none");
    }

    private static String normalise(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    private static void requireAccess(Actor actor, String assigned, String support) {
        if (!actor.admin() && !Objects.equals(actor.subject(), assigned) && !Objects.equals(actor.subject(), support)) throw notFound();
    }

    private static ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "Work order was not found");
    }
}
