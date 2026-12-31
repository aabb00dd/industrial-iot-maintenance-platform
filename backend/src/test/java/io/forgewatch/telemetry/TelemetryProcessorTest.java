package io.forgewatch.telemetry;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import jakarta.validation.Validation;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class TelemetryProcessorTest {
    @Test
    void mismatchedKeysAndMalformedRecordsNeverReachPersistence() throws Exception {
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            var metrics = new SimpleMeterRegistry();
            var json = new ObjectMapper().findAndRegisterModules();
            var store = mock(TelemetryStore.class);
            var processor = new TelemetryProcessor(store, json, factory.getValidator(), metrics);
            var event = new TelemetryEvent(UUID.randomUUID(), "CNC-01", Instant.now(), 50d, 2d, 80d, 100d, null, true, 1);
            assertThatThrownBy(() -> processor.receive(record("PMP-01", json.writeValueAsString(event))))
                    .isInstanceOf(InvalidTelemetry.class);
            assertThatThrownBy(() -> processor.receive(record("CNC-01", "{"))).isInstanceOf(InvalidTelemetry.class);
            verifyNoInteractions(store);
            assertThat(metrics.counter("forgewatch.telemetry.failures", "reason", "invalid").count()).isEqualTo(2);
        }
    }

    @Test
    void duplicateMetricDoesNotCountAsProcessedOrGenerateAlerts() throws Exception {
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            var metrics = new SimpleMeterRegistry();
            var json = new ObjectMapper().findAndRegisterModules();
            var store = mock(TelemetryStore.class);
            var processor = new TelemetryProcessor(store, json, factory.getValidator(), metrics);
            var event = new TelemetryEvent(UUID.randomUUID(), "CNC-01", Instant.now(), 50d, 2d, 80d, 100d, null, true, 1);
            when(store.ingest(event)).thenReturn(new TelemetryStore.Result("duplicate", 0));
            processor.receive(record("CNC-01", json.writeValueAsString(event)));
            verify(store).ingest(event);
            assertThat(metrics.counter("forgewatch.telemetry.events", "outcome", "duplicate").count()).isEqualTo(1);
            assertThat(metrics.find("forgewatch.alerts.generated").counter()).isNull();
        }
    }

    private static ConsumerRecord<String, String> record(String key, String payload) {
        return new ConsumerRecord<>(TelemetryEvent.TOPIC, 0, 0L, key, payload);
    }
}
