package io.forgewatch.telemetry;

import jakarta.validation.constraints.*;
import java.time.Instant;
import java.util.UUID;

public record TelemetryEvent(
        @NotNull UUID eventId,
        @NotBlank @Pattern(regexp = "[A-Z0-9][A-Z0-9-]{1,39}") String machineId,
        @NotNull Instant timestamp,
        @NotNull @DecimalMin("-60") @DecimalMax("400") Double temperature,
        @NotNull @DecimalMin("0") @DecimalMax("100") Double vibration,
        @NotNull @DecimalMin("0") @DecimalMax("100") Double utilisation,
        @NotNull @DecimalMin("0") @DecimalMax("10000000") Double operatingHours,
        @Min(0) @Max(100000) Integer rpm,
        @NotNull Boolean synthetic,
        @NotNull @Min(1) @Max(1) Integer schemaVersion) {
    public static final String TOPIC = "telemetry.v1";
    public static final String DEAD_LETTER = "telemetry.v1.dlt";
}
