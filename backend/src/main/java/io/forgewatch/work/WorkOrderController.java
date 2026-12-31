package io.forgewatch.work;

import io.forgewatch.api.ApiPage;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.context.annotation.Profile;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api")
@PreAuthorize("hasAnyRole('administrator','technician')")
@Profile("api")
class WorkOrderController {
    private final WorkOrders work;
    private final TechnicianDirectory directory;

    WorkOrderController(WorkOrders work, TechnicianDirectory directory) {
        this.work = work;
        this.directory = directory;
    }

    @GetMapping("/work-orders")
    ApiPage<WorkOrders.View> list(Authentication auth, @RequestParam(required = false) WorkOrder.Status status,
                                 @RequestParam(required = false) String equipmentId,
                                 @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime from,
                                 @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime to,
                                 @RequestParam(defaultValue = "0") @Min(0) @Max(10000) int page,
                                 @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return work.list(actor(auth), status, equipmentId, from, to, page, size);
    }

    @GetMapping("/work-orders/{id}")
    WorkOrders.View get(@PathVariable UUID id, Authentication auth) {
        return work.get(id, actor(auth));
    }

    @PostMapping("/work-orders")
    @ResponseStatus(HttpStatus.CREATED)
    WorkOrders.View create(@RequestBody @Valid WorkOrders.Create request, Authentication auth) {
        return work.create(request, actor(auth));
    }

    @PutMapping("/work-orders/{id}")
    WorkOrders.View update(@PathVariable UUID id, @RequestBody @Valid WorkOrders.Update request, Authentication auth) {
        return work.update(id, request, actor(auth));
    }

    @GetMapping("/work-orders/{id}/history")
    List<WorkOrders.Audit> history(@PathVariable UUID id, Authentication auth) {
        return work.history(id, actor(auth));
    }

    @GetMapping("/technicians")
    @PreAuthorize("hasRole('administrator')")
    List<TechnicianDirectory.Person> technicians() {
        return directory.list();
    }

    private static WorkOrders.Actor actor(Authentication auth) {
        var jwt = (org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken) auth;
        return new WorkOrders.Actor(auth.getName(), jwt.getToken().getSubject(), auth.getAuthorities().stream()
                .anyMatch(role -> role.getAuthority().equals("ROLE_administrator")));
    }
}
