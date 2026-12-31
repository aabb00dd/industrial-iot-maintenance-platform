package io.forgewatch.telemetry;

class InvalidTelemetry extends RuntimeException {
    InvalidTelemetry(String message) {
        super(message);
    }
}
