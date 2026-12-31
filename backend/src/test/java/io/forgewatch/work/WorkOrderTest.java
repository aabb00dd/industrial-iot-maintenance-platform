package io.forgewatch.work;

import org.junit.jupiter.api.Test;
import static io.forgewatch.work.WorkOrder.Status.*;
import static org.assertj.core.api.Assertions.assertThat;

class WorkOrderTest {
    @Test
    void requiresScheduledAndInProgressBeforeCompletion() {
        assertThat(OPEN.allows(COMPLETED)).isFalse();
        assertThat(OPEN.allows(SCHEDULED)).isTrue();
        assertThat(SCHEDULED.allows(IN_PROGRESS)).isTrue();
        assertThat(IN_PROGRESS.allows(COMPLETED)).isTrue();
        assertThat(COMPLETED.allows(IN_PROGRESS)).isFalse();
        assertThat(CANCELLED.allows(SCHEDULED)).isFalse();
    }
}
