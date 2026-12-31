package io.forgewatch.work;

import org.springframework.context.annotation.Profile;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.UUID;

@Profile("api")
interface WorkOrderRepository extends JpaRepository<WorkOrder, UUID> {}
