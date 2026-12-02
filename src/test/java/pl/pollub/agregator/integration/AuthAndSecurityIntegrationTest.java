package pl.pollub.agregator.integration;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.client.RestClient;
import pl.pollub.agregator.dto.CompanyDTO;
import pl.pollub.agregator.dto.auth.AuthResponse;
import pl.pollub.agregator.dto.auth.LoginRequest;
import pl.pollub.agregator.dto.auth.RegisterRequest;
import pl.pollub.agregator.entity.Role;
import pl.pollub.agregator.repository.CompanyRepository;
import pl.pollub.agregator.repository.OfferRepository;
import pl.pollub.agregator.repository.UserRepository;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Tag("integration")
@DisplayName("Authentication and Security Integration Tests")
class AuthAndSecurityIntegrationTest {

    @LocalServerPort
    private int port;

    @Autowired
    private OfferRepository offerRepository;

    @Autowired
    private CompanyRepository companyRepository;

    @Autowired
    private UserRepository userRepository;

    private RestClient restClient;

    @BeforeEach
    void setUp() {
        offerRepository.deleteAll();
        companyRepository.deleteAll();
        userRepository.deleteAll();
        restClient = RestClient.builder()
                .baseUrl("http://localhost:" + port)
                .build();
    }

    @Test
    @DisplayName("register and login should issue valid JWT tokens")
    void shouldRegisterAndLoginUser() {
        RegisterRequest registerRequest = RegisterRequest.builder()
                .username("janek")
                .email("janek@example.com")
                .password("secret123")
                .role(Role.EMPLOYER)
                .build();

        ResponseEntity<AuthResponse> registerResponse = restClient.post()
                .uri("/api/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .body(registerRequest)
                .retrieve()
                .toEntity(AuthResponse.class);

        assertEquals(HttpStatus.CREATED, registerResponse.getStatusCode());
        assertNotNull(registerResponse.getBody());
        assertNotNull(registerResponse.getBody().getToken());
        assertEquals(Role.EMPLOYER, registerResponse.getBody().getRole());

        LoginRequest loginRequest = LoginRequest.builder()
                .username("janek")
                .password("secret123")
                .build();

        ResponseEntity<AuthResponse> loginResponse = restClient.post()
                .uri("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .body(loginRequest)
                .retrieve()
                .toEntity(AuthResponse.class);

        assertEquals(HttpStatus.OK, loginResponse.getStatusCode());
        assertNotNull(loginResponse.getBody());
        assertFalse(loginResponse.getBody().getToken().isBlank());
    }

    @Test
    @DisplayName("register should return 409 Conflict when username already exists")
    void shouldRejectDuplicateRegistration() {
        RegisterRequest request = RegisterRequest.builder()
                .username("duplicateUser")
                .email("dup@example.com")
                .password("secret123")
                .role(Role.USER)
                .build();

        restClient.post()
                .uri("/api/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .body(request)
                .retrieve()
                .toBodilessEntity();

        Integer statusCode = restClient.post()
                .uri("/api/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .body(request)
                .exchange((req, res) -> res.getStatusCode().value());

        assertEquals(HttpStatus.CONFLICT.value(), statusCode);
    }

    @Test
    @DisplayName("role-based security should allow public GET and restrict POST /api/companies to EMPLOYER/ADMIN")
    void shouldEnforceRoleBasedAccessControl() {
        Integer publicGetStatus = restClient.get()
                .uri("/api/offers")
                .exchange((req, res) -> res.getStatusCode().value());
        assertEquals(HttpStatus.OK.value(), publicGetStatus);

        CompanyDTO companyPayload = CompanyDTO.builder().name("Acme").industry("IT").build();

        Integer anonymousPostStatus = restClient.post()
                .uri("/api/companies")
                .contentType(MediaType.APPLICATION_JSON)
                .body(companyPayload)
                .exchange((req, res) -> res.getStatusCode().value());
        assertTrue(anonymousPostStatus == HttpStatus.FORBIDDEN.value()
                || anonymousPostStatus == HttpStatus.UNAUTHORIZED.value());

        AuthResponse regularUser = restClient.post()
                .uri("/api/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .body(RegisterRequest.builder()
                        .username("regularUser")
                        .email("user@example.com")
                        .password("pass123")
                        .role(Role.USER)
                        .build())
                .retrieve()
                .body(AuthResponse.class);

        assertNotNull(regularUser);
        Integer userPostStatus = restClient.post()
                .uri("/api/companies")
                .header("Authorization", "Bearer " + regularUser.getToken())
                .contentType(MediaType.APPLICATION_JSON)
                .body(companyPayload)
                .exchange((req, res) -> res.getStatusCode().value());
        assertEquals(HttpStatus.FORBIDDEN.value(), userPostStatus);
    }
}
