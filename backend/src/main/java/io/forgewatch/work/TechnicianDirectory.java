package io.forgewatch.work;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.util.List;

@Component
@Profile("api")
class TechnicianDirectory {
    @JsonIgnoreProperties(ignoreUnknown = true)
    record Person(String id, String username, String firstName, String lastName, boolean enabled) {}
    @JsonIgnoreProperties(ignoreUnknown = true)
    record Token(@JsonProperty("access_token") String accessToken) {}
    private final RestClient keycloak;
    private final String secret;

    TechnicianDirectory(@Value("${app.keycloak-admin-url}") String url,
                        @Value("${app.directory-secret}") String secret) {
        var requests = new SimpleClientHttpRequestFactory();
        requests.setConnectTimeout(Duration.ofSeconds(2));
        requests.setReadTimeout(Duration.ofSeconds(3));
        this.keycloak = RestClient.builder().baseUrl(url).requestFactory(requests).build();
        this.secret = secret;
    }

    List<Person> list() {
        if (secret.isBlank()) throw unavailable();
        var credentials = new LinkedMultiValueMap<String, String>();
        credentials.add("grant_type", "client_credentials");
        try {
            Token token = keycloak.post().uri("/realms/forgewatch/protocol/openid-connect/token")
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .headers(headers -> headers.setBasicAuth("forgewatch-directory", secret))
                    .body(credentials).retrieve().body(Token.class);
            if (token == null || token.accessToken() == null) throw unavailable();
            List<Person> people = keycloak.get().uri("/admin/realms/forgewatch/roles/technician/users?max=500")
                    .headers(headers -> headers.setBearerAuth(token.accessToken()))
                    .retrieve().body(new ParameterizedTypeReference<>() {});
            return people == null ? List.of() : people.stream().filter(Person::enabled).toList();
        } catch (RestClientException error) {
            org.slf4j.LoggerFactory.getLogger(TechnicianDirectory.class)
                    .warn("Technician directory request failed ({})", error.getClass().getSimpleName());
            throw unavailable();
        }
    }

    String technicianSubject(String handle) {
        return list().stream().filter(person -> person.username().equals(handle)).map(Person::id).findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "Select an enabled technician"));
    }

    private static ResponseStatusException unavailable() {
        return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Technician directory temporarily unavailable");
    }
}
