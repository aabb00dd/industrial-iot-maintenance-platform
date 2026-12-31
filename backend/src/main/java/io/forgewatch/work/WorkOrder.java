package io.forgewatch.work;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;

@Entity
@Table(name = "work_order")
class WorkOrder {
    enum Status {
        OPEN, SCHEDULED, IN_PROGRESS, COMPLETED, CANCELLED;

        boolean allows(Status next) {
            if (next == this) return this != COMPLETED && this != CANCELLED;
            Set<Status> allowed = switch (this) {
                case OPEN -> Set.of(SCHEDULED, CANCELLED);
                case SCHEDULED -> Set.of(IN_PROGRESS, CANCELLED);
                case IN_PROGRESS -> Set.of(COMPLETED, SCHEDULED, CANCELLED);
                case COMPLETED, CANCELLED -> Set.of();
            };
            return allowed.contains(next);
        }
    }

    enum Priority { LOW, NORMAL, HIGH, URGENT }

    @Id UUID id;
    @Column(name = "equipment_id", nullable = false) String equipmentId;
    @Column(name = "alert_id") UUID alertId;
    String title;
    String description;
    @Enumerated(EnumType.STRING) Priority priority;
    @Enumerated(EnumType.STRING) Status status;
    String technician;
    String supportTechnician;
    String technicianSubject;
    String supportSubject;
    Instant scheduledFor;
    Instant dueAt;
    Instant createdAt;
    Instant updatedAt;
    @Version long version;

    protected WorkOrder() {}

    WorkOrder(String equipmentId, UUID alertId, String title, String description, Priority priority) {
        this.id = UUID.randomUUID();
        this.equipmentId = equipmentId;
        this.alertId = alertId;
        this.title = title;
        this.description = description;
        this.priority = priority;
        this.status = Status.OPEN;
        this.createdAt = Instant.now();
        this.updatedAt = createdAt;
    }
}
