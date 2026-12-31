package io.forgewatch.work;

import io.forgewatch.telemetry.TelemetryEvent;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.utility.DockerImageName;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@Testcontainers
@SpringBootTest
@ActiveProfiles({"api", "processor"})
@AutoConfigureMockMvc
class PlatformIT {
    @Container static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17.12-alpine");
    @Container static final KafkaContainer KAFKA = new KafkaContainer(DockerImageName.parse("apache/kafka:4.1.1"));
    @Container static final GenericContainer<?> REDIS = new GenericContainer<>("redis:8.6.1-alpine").withExposedPorts(6379);

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
        registry.add("spring.data.redis.host", REDIS::getHost);
        registry.add("spring.data.redis.port", REDIS::getFirstMappedPort);
        registry.add("app.kafka-concurrency", () -> 1);
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcClient db;
    @Autowired KafkaTemplate<String, String> kafka;
    @Autowired org.springframework.data.redis.core.StringRedisTemplate redis;
    @MockitoBean TechnicianDirectory directory;

    @Test
    void realTelemetryDeduplicatesAndDelayedEventsCannotRegressMachineState() throws Exception {
        register("IT-CNC");
        mvc.perform(get("/api/equipment/IT-CNC").with(role("operator", "operator")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("OFFLINE"));
        assertThat(redis.hasKey("forgewatch:equipment:IT-CNC:0")).isTrue();
        UUID uuid = UUID.randomUUID();
        Instant now = Instant.now();
        String current = event(uuid, now, 95);
        send(current);
        send(current);
        send(event(UUID.randomUUID(), now.minusSeconds(10), 50));
        send("{}");
        await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> {
            assertThat(db.sql("select count(*) from telemetry where equipment_id='IT-CNC'").query(Long.class).single()).isEqualTo(2);
            assertThat(db.sql("select count(*) from alert where equipment_id='IT-CNC'").query(Long.class).single()).isOne();
            assertThat(db.sql("select last_event_id from equipment where id='IT-CNC'").query(UUID.class).single()).isEqualTo(uuid);
        });
        mvc.perform(get("/api/equipment/IT-CNC/telemetry").with(role("operator", "operator"))
                        .param("minutes", "2").param("limit", "1").param("averaged", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].temperature").value(72.5));
    }

    @Test
    void rejectsUnauthenticatedAndUnauthorisedRequestsAndReturnsConflictForOldVersion() throws Exception {
        register("IT-WORK");
        mvc.perform(get("/api/equipment")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/work-orders").with(role("operator", "operator"))).andExpect(status().isForbidden());
        var response = mvc.perform(post("/api/work-orders").with(role("technician", "tech"))
                        .contentType("application/json").content("""
                            {"equipmentId":"IT-WORK","title":"Inspect bearing","description":"Inspect bearing housing",
                             "priority":"NORMAL","technician":"tech","scheduledFor":"2026-03-08T10:00:00Z"}
                            """))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("SCHEDULED"))
                .andReturn().getResponse().getContentAsString();
        String id = new tools.jackson.databind.ObjectMapper().readTree(response).get("id").asText();
        String update = """
                {"version":0,"status":"IN_PROGRESS","technician":"tech","priority":"NORMAL",
                 "scheduledFor":"2026-03-08T10:00:00Z","note":"Inspection started"}
                """;
        mvc.perform(put("/api/work-orders/" + id).with(role("technician", "tech"))
                .contentType("application/json").content(update)).andExpect(status().isOk());
        mvc.perform(put("/api/work-orders/" + id).with(role("technician", "tech"))
                .contentType("application/json").content(update)).andExpect(status().isConflict());
        mvc.perform(get("/api/work-orders/" + id).with(role("technician", "other"))).andExpect(status().isNotFound());
        mvc.perform(get("/api/work-orders/" + id).with(role("technician", "renamed", "tech"))).andExpect(status().isOk());
    }

    private void register(String id) throws Exception {
        mvc.perform(post("/api/equipment").with(role("administrator", "admin"))
                .contentType("application/json").content("""
                    {"id":"%s","name":"Integration test machine","machineType":"CNC",
                     "productionLine":"Test line","location":"Test Bay","installedOn":"2023-01-02"}
                    """.formatted(id))).andExpect(status().isCreated())
                .andExpect(jsonPath("$.metadata.serviceMode").value(false));
    }

    private void send(String value) throws Exception {
        kafka.send(TelemetryEvent.TOPIC, "IT-CNC", value).get(10, TimeUnit.SECONDS);
    }

    private String event(UUID event, Instant occurred, double temp) {
        return """
            {"eventId":"%s","machineId":"IT-CNC","timestamp":"%s","temperature":%s,"vibration":2,
             "utilisation":80,"operatingHours":10,"synthetic":true,"schemaVersion":1}
            """.formatted(event, occurred, temp);
    }

    private static RequestPostProcessor role(String role, String handle) {
        return role(role, handle, handle);
    }

    private static RequestPostProcessor role(String role, String handle, String subject) {
        return jwt().jwt(token -> token.subject(subject).claim("preferred_username", handle))
                .authorities(new SimpleGrantedAuthority("ROLE_" + role));
    }
}
