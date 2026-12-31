package io.forgewatch.telemetry;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;
import java.util.Random;
import java.util.UUID;

@Component
@Profile("simulator")
class MachineSimulator {
    private static final Logger log = LoggerFactory.getLogger(MachineSimulator.class);
    private static final List<String> MACHINES = List.of("CNC-101", "PRS-204", "PMP-302", "CVY-407",
            "RBT-512", "CNC-108", "PMP-309", "CVY-410");
    private final KafkaTemplate<String, String> kafka;
    private final ObjectMapper json;
    private final MeterRegistry metrics;
    private final boolean faults;
    private final Random random = new Random(1904);
    private final Instant started = Instant.now();

    MachineSimulator(KafkaTemplate<String, String> kafka, ObjectMapper json, MeterRegistry metrics,
                     @Value("${app.simulator-faults}") boolean faults) {
        this.kafka = kafka;
        this.json = json;
        this.metrics = metrics;
        this.faults = faults;
    }

    @Scheduled(fixedDelayString = "${app.simulator-period-ms}")
    void publish() throws JsonProcessingException {
        Instant now = Instant.now();
        long elapsed = now.getEpochSecond() - started.getEpochSecond();
        long cycle = elapsed % 180;
        for (int i = 0; i < MACHINES.size(); i++) {
            if (faults && i == 6 && cycle >= 85 && cycle < 155) continue;
            String machine = MACHINES.get(i);
            double temperature = 52 + i * 1.5 + 4 * Math.sin(elapsed / 16.0 + i) + random.nextDouble() * 2;
            double vibration = 1.5 + 0.4 * Math.sin(elapsed / 9.0 + i) + random.nextDouble() * 0.4;
            double utilisation = 73 + 12 * Math.sin(elapsed / 19.0 + i) + random.nextDouble() * 5;
            if (faults && i == 1 && (cycle < 30 || cycle >= 140)) temperature += 42;
            if (faults && i == 2 && cycle < 50) vibration += 3.2;
            if (faults && i == 4 && cycle >= 35 && cycle < 80) utilisation = 16 + random.nextDouble() * 3;
            Integer rpm = switch (i) {
                case 0, 5 -> 1500 + random.nextInt(220);
                case 2, 6 -> 1050 + random.nextInt(110);
                default -> null;
            };
            var event = new TelemetryEvent(UUID.randomUUID(), machine, now, temperature, vibration, utilisation,
                    2200 + 240 * i + elapsed / 3600.0, rpm, true, 1);
            kafka.send(TelemetryEvent.TOPIC, machine, json.writeValueAsString(event)).whenComplete((sent, error) -> {
                metrics.counter("forgewatch.simulator.events", "outcome", error == null ? "sent" : "failed").increment();
                if (error != null) log.debug("Simulator publish failed for {}", machine);
            });
        }
    }
}
