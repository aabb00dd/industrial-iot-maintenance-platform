package io.forgewatch.telemetry;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.ObjectReader;
import tools.jackson.databind.cfg.CoercionAction;
import tools.jackson.databind.cfg.CoercionInputShape;
import tools.jackson.databind.type.LogicalType;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.validation.Validator;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.TopicPartition;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaAdmin;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.listener.ContainerPausingBackOffHandler;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.stereotype.Component;
import org.springframework.util.backoff.ExponentialBackOff;

import java.time.Instant;

@Component
@Profile("processor")
class TelemetryProcessor {
    private static final Logger log = LoggerFactory.getLogger(TelemetryProcessor.class);
    private final TelemetryStore store;
    private final ObjectReader events;
    private final Validator validator;
    private final MeterRegistry metrics;

    TelemetryProcessor(TelemetryStore store, ObjectMapper json, Validator validator, MeterRegistry metrics) {
        this.store = store;
        var builder = json.rebuild();
        for (LogicalType type : new LogicalType[] { LogicalType.Float, LogicalType.Integer, LogicalType.Boolean }) {
            builder.withCoercionConfig(type, config -> config.setCoercion(CoercionInputShape.String, CoercionAction.Fail));
        }
        builder.withCoercionConfig(LogicalType.Integer,
                config -> config.setCoercion(CoercionInputShape.Float, CoercionAction.Fail));
        builder.withCoercionConfig(LogicalType.Textual,
                config -> config.setCoercion(CoercionInputShape.Integer, CoercionAction.Fail));
        this.events = builder.build().readerFor(TelemetryEvent.class);
        this.validator = validator;
        this.metrics = metrics;
    }

    @KafkaListener(topics = TelemetryEvent.TOPIC, concurrency = "${app.kafka-concurrency}")
    public void receive(ConsumerRecord<String, String> record) {
        try {
            TelemetryEvent event = decode(record.value());
            if (!event.machineId().equals(record.key())) throw new InvalidTelemetry("Key must match machineId");
            if (event.timestamp().isBefore(Instant.EPOCH) || event.timestamp().isAfter(Instant.now().plusSeconds(30))) {
                throw new InvalidTelemetry("Invalid event timestamp");
            }
            TelemetryStore.Result result = store.ingest(event);
            metrics.counter("forgewatch.telemetry.events", "outcome", result.outcome()).increment();
            if (result.alerts() > 0) metrics.counter("forgewatch.alerts.generated").increment(result.alerts());
        } catch (RuntimeException error) {
            metrics.counter("forgewatch.telemetry.failures", "reason",
                    error instanceof InvalidTelemetry ? "invalid" : "processing").increment();
            throw error;
        }
    }

    private TelemetryEvent decode(String payload) {
        if (payload == null || payload.length() > 8192) throw new InvalidTelemetry("Invalid event payload size");
        try {
            TelemetryEvent event = events.readValue(payload);
            if (event == null || !validator.validate(event).isEmpty()) throw new InvalidTelemetry("Event failed schema validation");
            return event;
        } catch (JacksonException e) {
            throw new InvalidTelemetry("Malformed telemetry JSON");
        }
    }

    @Scheduled(fixedDelayString = "${app.stale-check-ms}")
    void detectMissingTelemetry() {
        try {
            for (String id : store.staleCandidates()) {
                int created = store.checkStaleness(id);
                if (created > 0) metrics.counter("forgewatch.alerts.generated").increment(created);
            }
        } catch (RuntimeException e) {
            log.warn("Staleness check deferred ({})", e.getClass().getSimpleName());
        }
    }
}

@Configuration
@Profile("processor")
class KafkaProcessingConfig {
    @Bean
    KafkaAdmin.NewTopics telemetryTopics() {
        return new KafkaAdmin.NewTopics(
                TopicBuilder.name(TelemetryEvent.TOPIC).partitions(6).build(),
                TopicBuilder.name(TelemetryEvent.DEAD_LETTER).partitions(6).build());
    }

    @Bean
    ThreadPoolTaskScheduler retryScheduler() {
        ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
        scheduler.setPoolSize(2);
        scheduler.setThreadNamePrefix("telemetry-scheduler-");
        return scheduler;
    }

    @Bean
    DefaultErrorHandler telemetryErrors(KafkaTemplate<String, String> kafka, ThreadPoolTaskScheduler retryScheduler,
                                        MeterRegistry metrics, org.springframework.kafka.config.KafkaListenerEndpointRegistry registry) {
        var recoverer = new DeadLetterPublishingRecoverer(kafka,
                (record, error) -> new TopicPartition(TelemetryEvent.DEAD_LETTER, record.partition()));
        recoverer.setFailIfSendResultIsError(true);
        var backoff = new ExponentialBackOff(500, 2);
        backoff.setMaxInterval(10_000);
        var pauser = new org.springframework.kafka.listener.ListenerContainerPauseService(registry, retryScheduler);
        var handler = new DefaultErrorHandler((record, error) -> {
            recoverer.accept(record, error);
            metrics.counter("forgewatch.telemetry.deadletter").increment();
        }, backoff, new ContainerPausingBackOffHandler(pauser));
        handler.addNotRetryableExceptions(InvalidTelemetry.class);
        return handler;
    }
}
