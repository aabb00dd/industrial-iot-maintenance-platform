package io.forgewatch.api;

import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.ConstraintViolationException;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.*;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.util.LinkedHashMap;

@RestControllerAdvice
@Profile("api")
class ApiErrors {
    @ExceptionHandler(MethodArgumentNotValidException.class)
    ProblemDetail fields(MethodArgumentNotValidException e) {
        var fields = new LinkedHashMap<String, String>();
        e.getBindingResult().getFieldErrors().forEach(error -> fields.putIfAbsent(error.getField(), error.getDefaultMessage()));
        ProblemDetail problem = problem(HttpStatus.BAD_REQUEST, "Check the submitted fields");
        problem.setProperty("fields", fields);
        return problem;
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class,
            ConstraintViolationException.class, HandlerMethodValidationException.class})
    ProblemDetail invalid() {
        return problem(HttpStatus.BAD_REQUEST, "Invalid request parameters or body");
    }

    @ExceptionHandler(ResponseStatusException.class)
    ProblemDetail known(ResponseStatusException e) {
        return problem(e.getStatusCode(), e.getReason());
    }

    @ExceptionHandler({OptimisticLockingFailureException.class, jakarta.persistence.OptimisticLockException.class})
    ProblemDetail conflict() {
        return problem(HttpStatus.CONFLICT, "This record changed. Reload it before applying your changes.");
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    ProblemDetail constraint() {
        return problem(HttpStatus.CONFLICT, "The request conflicts with an existing record or database constraint");
    }

    @ExceptionHandler(AccessDeniedException.class)
    ProblemDetail denied() {
        return problem(HttpStatus.FORBIDDEN, "Access denied");
    }

    @ExceptionHandler(DataAccessException.class)
    ProblemDetail unavailable(DataAccessException e) {
        LoggerFactory.getLogger(ApiErrors.class).warn("Data access failed ({})", e.getClass().getSimpleName());
        return problem(HttpStatus.SERVICE_UNAVAILABLE, "Persistence temporarily unavailable");
    }

    private static ProblemDetail problem(HttpStatusCode status, String message) {
        var problem = ProblemDetail.forStatusAndDetail(status, message);
        problem.setProperty("requestId", MDC.get("request_id"));
        return problem;
    }

    static void writeSecurity(HttpServletResponse response, int status, String detail) throws IOException {
        response.setStatus(status);
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.getWriter().write("""
                {"type":"about:blank","status":%d,"detail":"%s","requestId":"%s"}
                """.formatted(status, detail, java.util.Objects.toString(MDC.get("request_id"), "")));
    }
}
