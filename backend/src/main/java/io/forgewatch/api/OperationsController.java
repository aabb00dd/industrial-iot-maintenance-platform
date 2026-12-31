package io.forgewatch.api;

import io.forgewatch.api.EquipmentCatalog.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.context.annotation.Profile;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api")
@Profile("api")
class OperationsController {
    private final EquipmentCatalog equipment;
    private final OperationsService operations;

    OperationsController(EquipmentCatalog equipment, OperationsService operations) {
        this.equipment = equipment;
        this.operations = operations;
    }

    @GetMapping("/me")
    Identity identity(Authentication auth) {
        return new Identity(auth.getName(), auth.getAuthorities().stream()
                .map(authority -> authority.getAuthority().substring(5)).toList());
    }

    @GetMapping("/overview")
    OperationsService.Overview overview() {
        return operations.overview();
    }

    @GetMapping("/equipment")
    ApiPage<Machine> list(@RequestParam(required = false) @Size(max = 100) String search,
                          @RequestParam(required = false) MachineType type,
                          @RequestParam(required = false) @Size(max = 80) String line,
                          @RequestParam(required = false) Status status,
                          @RequestParam(defaultValue = "NAME") Sort sort,
                          @RequestParam(defaultValue = "0") @Min(0) @Max(10000) int page,
                          @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return equipment.list(search, type, line, status, sort, page, size);
    }

    @PostMapping("/equipment")
    @PreAuthorize("hasRole('administrator')")
    @ResponseStatus(HttpStatus.CREATED)
    Machine create(@RequestBody @Valid EquipmentInput input) {
        equipment.create(input);
        return equipment.detail(input.id());
    }

    @PutMapping("/equipment/{id}")
    @PreAuthorize("hasRole('administrator')")
    Machine update(@PathVariable String id, @RequestBody @Valid EquipmentInput input) {
        equipment.update(id, input);
        return equipment.detail(id);
    }

    @GetMapping("/equipment/{id}")
    Machine detail(@PathVariable String id) {
        return equipment.detail(id);
    }

    @GetMapping("/equipment/{id}/telemetry")
    List<Sample> samples(@PathVariable String id,
                         @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime from,
                         @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime to,
                         @RequestParam(defaultValue = "60") @Min(1) @Max(1440) int minutes,
                         @RequestParam(defaultValue = "300") @Min(1) @Max(1500) int limit,
                         @RequestParam(defaultValue = "false") boolean averaged) {
        OffsetDateTime end = to == null ? OffsetDateTime.now(ZoneOffset.UTC) : to;
        OffsetDateTime start = from == null ? end.minusMinutes(minutes) : from;
        return averaged ? equipment.averagedSamples(id, start, end, limit) : equipment.samples(id, start, end, limit);
    }

    @GetMapping("/equipment/{id}/maintenance-history")
    List<OperationsService.ServiceRecord> history(@PathVariable String id) {
        equipment.requireEquipment(id);
        return operations.maintenanceHistory(id);
    }

    @GetMapping("/alerts")
    ApiPage<OperationsService.Alert> alerts(@RequestParam(defaultValue = "ACTIVE") OperationsService.AlertScope scope,
                                           @RequestParam(required = false) String equipmentId,
                                           @RequestParam(required = false) OperationsService.Severity severity,
                                           @RequestParam(defaultValue = "0") @Min(0) @Max(10000) int page,
                                           @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return operations.listAlerts(scope, equipmentId, severity, page, size);
    }

    @GetMapping("/alerts/{id}")
    OperationsService.Alert alert(@PathVariable UUID id) {
        return operations.alert(id, false);
    }

    @PostMapping("/alerts/{id}/acknowledge")
    OperationsService.Alert acknowledge(@PathVariable UUID id, Authentication auth) {
        return operations.changeAlert(id, false, auth.getName());
    }

    @PostMapping("/alerts/{id}/resolve")
    @PreAuthorize("hasAnyRole('administrator','technician')")
    OperationsService.Alert resolve(@PathVariable UUID id, Authentication auth) {
        return operations.changeAlert(id, true, auth.getName());
    }

    @GetMapping("/alerts/{id}/history")
    List<OperationsService.AlertAudit> alertHistory(@PathVariable UUID id) {
        return operations.alertHistory(id);
    }

    @GetMapping("/thresholds")
    @PreAuthorize("hasRole('administrator')")
    List<OperationsService.RuleSetting> thresholds() {
        return operations.settings();
    }

    @PutMapping("/thresholds/{machineType}")
    @PreAuthorize("hasRole('administrator')")
    OperationsService.RuleSetting configure(@PathVariable MachineType machineType,
                                           @RequestBody @Valid OperationsService.RuleInput input) {
        return operations.configure(machineType, input);
    }

    record Identity(String username, List<String> roles) {}
}
