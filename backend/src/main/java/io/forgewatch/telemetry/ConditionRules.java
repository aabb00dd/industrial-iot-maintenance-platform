package io.forgewatch.telemetry;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class ConditionRules {
    private ConditionRules() {}

    public record Limits(double tempWarning, double tempCritical, double vibWarning, double vibCritical,
                         double minUtilisation, int staleSeconds) {}
    public record Finding(String severity, String detail) {}

    static Map<String, Finding> evaluate(TelemetryEvent event, Limits limits, List<Double> previousVibration) {
        Map<String, Finding> findings = new LinkedHashMap<>();
        threshold(findings, "TEMPERATURE", event.temperature(), limits.tempWarning(), limits.tempCritical(),
                "Temperature", "°C");
        threshold(findings, "VIBRATION", event.vibration(), limits.vibWarning(), limits.vibCritical(),
                "Vibration", "mm/s");
        if (event.utilisation() < limits.minUtilisation()) {
            String severity = event.utilisation() < limits.minUtilisation() / 2 ? "CRITICAL" : "WARNING";
            findings.put("UTILISATION", new Finding(severity,
                    String.format(java.util.Locale.ROOT, "Utilisation fell to %.1f%%", event.utilisation())));
        }
        // Three increasing samples plus the current reading. Evaluate in event-time order.
        if (previousVibration.size() == 3 && event.vibration() < limits.vibWarning()
                && previousVibration.get(2) < previousVibration.get(1)
                && previousVibration.get(1) < previousVibration.get(0)
                && previousVibration.get(0) < event.vibration()
                && event.vibration() - previousVibration.get(2) >= 1.2) {
            findings.put("DETERIORATION", new Finding("WARNING", "Vibration rose by at least 1.2 mm/s across four samples"));
        }
        return findings;
    }

    private static void threshold(Map<String, Finding> findings, String rule, double value,
                                  double warning, double critical, String label, String units) {
        if (value >= warning) {
            findings.put(rule, new Finding(value >= critical ? "CRITICAL" : "WARNING",
                    String.format(java.util.Locale.ROOT, "%s reached %.1f %s", label, value, units)));
        }
    }
}
