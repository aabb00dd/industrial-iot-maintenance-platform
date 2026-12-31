package io.forgewatch.api;

import jakarta.servlet.FilterChain;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Configuration
@Profile("api")
@EnableMethodSecurity
class ApiSecurity {
    @Bean
    JwtDecoder jwtDecoder(@Value("${app.issuer}") String issuer, @Value("${app.extra-issuer}") String extra,
                          @Value("${app.jwks}") String jwks) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withJwkSetUri(jwks).build();
        var defaults = JwtValidators.createDefault();
        decoder.setJwtValidator(token -> {
            String actual = token.getClaimAsString("iss");
            String username = token.getClaimAsString("preferred_username");
            if (actual == null || (!actual.equals(issuer) && (extra.isBlank() || !actual.equals(extra)))
                    || token.getAudience() == null || !token.getAudience().contains("forgewatch-api")
                    || token.getSubject() == null || token.getSubject().isBlank() || token.getSubject().length() > 100
                    || username == null || username.isBlank() || username.length() > 100) {
                return OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", "Invalid token claims", null));
            }
            return defaults.validate(token);
        });
        return decoder;
    }

    @Bean
    SecurityFilterChain apiChain(HttpSecurity http) throws Exception {
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setPrincipalClaimName("preferred_username");
        converter.setJwtGrantedAuthoritiesConverter(jwt -> {
            Map<String, Object> realm = jwt.getClaimAsMap("realm_access");
            if (realm == null || !(realm.get("roles") instanceof Collection<?> roles)) return List.of();
            return roles.stream().filter(List.of("administrator", "technician", "operator")::contains)
                    .<GrantedAuthority>map(role -> new SimpleGrantedAuthority("ROLE_" + role)).toList();
        });
        return http.sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .csrf(csrf -> csrf.disable())
                .authorizeHttpRequests(auth -> auth
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers("/actuator/health/**", "/actuator/prometheus").permitAll()
                        .requestMatchers(HttpMethod.GET, "/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html").permitAll()
                        .requestMatchers("/api/**").hasAnyRole("administrator", "technician", "operator")
                        .anyRequest().denyAll())
                .oauth2ResourceServer(oauth -> oauth.jwt(jwt -> jwt.jwtAuthenticationConverter(converter))
                        .authenticationEntryPoint((req, res, e) -> {
                            res.setHeader("WWW-Authenticate", "Bearer");
                            ApiErrors.writeSecurity(res, 401, "Authentication required");
                        })
                        .accessDeniedHandler((req, res, e) -> ApiErrors.writeSecurity(res, 403, "Access denied")))
                .exceptionHandling(errors -> errors.accessDeniedHandler(
                        (req, res, e) -> ApiErrors.writeSecurity(res, 403, "Access denied")))
                .build();
    }
}

@Configuration
@Profile("!api")
class WorkerSecurity {
    @Bean
    SecurityFilterChain workerChain(HttpSecurity http) throws Exception {
        return http.authorizeHttpRequests(auth -> auth
                .requestMatchers("/actuator/health/**", "/actuator/prometheus").permitAll()
                .anyRequest().denyAll()).build();
    }
}

@Component
@Profile("api")
@Order(-110)
class CorrelationFilter extends OncePerRequestFilter {
    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (!request.getRequestURI().startsWith("/api/")) {
            chain.doFilter(request, response);
            return;
        }
        String id = request.getHeader("X-Request-ID");
        if (id == null || !id.matches("[A-Za-z0-9._-]{1,64}")) id = UUID.randomUUID().toString();
        response.setHeader("X-Request-ID", id);
        long started = System.nanoTime();
        try (var ignored = MDC.putCloseable("request_id", id)) {
            try {
                chain.doFilter(request, response);
            } finally {
                // URI templates avoid logging identifier values and query strings.
                Object route = request.getAttribute(org.springframework.web.servlet.HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
                LoggerFactory.getLogger(CorrelationFilter.class).atDebug()
                        .addKeyValue("method", request.getMethod()).addKeyValue("route", route)
                        .addKeyValue("status", response.getStatus())
                        .addKeyValue("duration_ms", (System.nanoTime() - started) / 1_000_000)
                        .log("API request");
            }
        }
    }
}
