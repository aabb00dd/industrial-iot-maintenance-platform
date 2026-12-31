package io.forgewatch.telemetry;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class ConditionRulesTest {
    private static final ConditionRules.Limits LIMITS = new ConditionRules.Limits(70, 85, 4.5, 7, 25, 45);

    @Test
    void separatesWarningFromCriticalAndDetectsUnderUtilisation() {
        var findings = ConditionRules.evaluate(reading(90, 5, 8), LIMITS, List.of());
        assertThat(findings.get("TEMPERATURE").severity()).isEqualTo("CRITICAL");
        assertThat(findings.get("VIBRATION").severity()).isEqualTo("WARNING");
        assertThat(findings.get("UTILISATION").severity()).isEqualTo("CRITICAL");
    }

    @Test
    void deteriorationRequiresFourRisingSamplesBelowTheVibrationLimit() {
        assertThat(ConditionRules.evaluate(reading(52, 4.1, 80), LIMITS, List.of(3.5, 3.1, 2.8)))
                .containsOnlyKeys("DETERIORATION");
        assertThat(ConditionRules.evaluate(reading(52, 4.1, 80), LIMITS, List.of(3.5, 3.1, 3.5))).isEmpty();
        assertThat(ConditionRules.evaluate(reading(52, 7.1, 80), LIMITS, List.of(3.5, 3.1, 2.8)))
                .containsOnlyKeys("VIBRATION");
    }

    private TelemetryEvent reading(double temperature, double vibration, double utilisation) {
        return new TelemetryEvent(UUID.randomUUID(), "CNC-101", Instant.now(), temperature, vibration, utilisation,
                100d, 1700, true, 1);
    }
}
