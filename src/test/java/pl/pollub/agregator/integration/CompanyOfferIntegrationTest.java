package pl.pollub.agregator.integration;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.client.RestClient;
import pl.pollub.agregator.dto.CompanyDTO;
import pl.pollub.agregator.dto.OfferDTO;
import pl.pollub.agregator.dto.auth.AuthResponse;
import pl.pollub.agregator.dto.auth.RegisterRequest;
import pl.pollub.agregator.entity.Role;
import pl.pollub.agregator.repository.CompanyRepository;
import pl.pollub.agregator.repository.OfferRepository;
import pl.pollub.agregator.repository.UserRepository;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Tag("integration")
@DisplayName("Company and Offer End-to-End Integration Tests")
class CompanyOfferIntegrationTest {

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
    @DisplayName("employer should create a company and publish offers retrievable via REST endpoints")
    void shouldCreateCompanyAndPersistOffers() {
        String employerToken = registerAndGetToken("employerA", Role.EMPLOYER);

        CompanyDTO createdCompany = restClient.post()
                .uri("/api/companies")
                .header("Authorization", "Bearer " + employerToken)
                .contentType(MediaType.APPLICATION_JSON)
                .body(CompanyDTO.builder().name("PollubSoft").industry("Software").build())
                .retrieve()
                .body(CompanyDTO.class);

        assertNotNull(createdCompany);
        assertNotNull(createdCompany.getId());

        ResponseEntity<OfferDTO> createdOffer = restClient.post()
                .uri("/api/offers")
                .header("Authorization", "Bearer " + employerToken)
                .contentType(MediaType.APPLICATION_JSON)
                .body(OfferDTO.builder()
                        .title("Java Engineer")
                        .location("Lublin")
                        .companyId(createdCompany.getId())
                        .build())
                .retrieve()
                .toEntity(OfferDTO.class);

        assertEquals(HttpStatus.CREATED, createdOffer.getStatusCode());
        assertNotNull(createdOffer.getBody());

        List<OfferDTO> companyOffers = restClient.get()
                .uri("/api/companies/{id}/offers", createdCompany.getId())
                .retrieve()
                .body(new ParameterizedTypeReference<>() {});

        assertNotNull(companyOffers);
        assertEquals(1, companyOffers.size());
        assertEquals("Java Engineer", companyOffers.get(0).getTitle());
    }

    @Test
    @DisplayName("soft-deleting a company should exclude it from active listings while keeping it in includeInactive")
    void shouldSoftDeleteCompanyAndFilterActiveListings() {
        String employerToken = registerAndGetToken("employerSoft", Role.EMPLOYER);

        CompanyDTO createdCompany = restClient.post()
                .uri("/api/companies")
                .header("Authorization", "Bearer " + employerToken)
                .contentType(MediaType.APPLICATION_JSON)
                .body(CompanyDTO.builder().name("TempCorp").industry("Logistics").build())
                .retrieve()
                .body(CompanyDTO.class);

        assertNotNull(createdCompany);

        Integer deleteStatus = restClient.delete()
                .uri("/api/companies/{id}/soft", createdCompany.getId())
                .header("Authorization", "Bearer " + employerToken)
                .exchange((req, res) -> res.getStatusCode().value());

        assertEquals(HttpStatus.NO_CONTENT.value(), deleteStatus);

        List<CompanyDTO> activeCompanies = restClient.get()
                .uri("/api/companies")
                .retrieve()
                .body(new ParameterizedTypeReference<>() {});

        List<CompanyDTO> allCompanies = restClient.get()
                .uri("/api/companies?includeInactive=true")
                .retrieve()
                .body(new ParameterizedTypeReference<>() {});

        assertNotNull(activeCompanies);
        assertTrue(activeCompanies.isEmpty());
        assertNotNull(allCompanies);
        assertEquals(1, allCompanies.size());
    }

    @Test
    @DisplayName("employer should be forbidden from modifying another employer's company")
    void shouldPreventCrossEmployerModification() {
        String ownerToken = registerAndGetToken("ownerEmp", Role.EMPLOYER);
        String intruderToken = registerAndGetToken("otherEmp", Role.EMPLOYER);

        CompanyDTO createdCompany = restClient.post()
                .uri("/api/companies")
                .header("Authorization", "Bearer " + ownerToken)
                .contentType(MediaType.APPLICATION_JSON)
                .body(CompanyDTO.builder().name("OwnerCorp").industry("FinTech").build())
                .retrieve()
                .body(CompanyDTO.class);

        assertNotNull(createdCompany);

        Integer updateStatus = restClient.put()
                .uri("/api/companies/{id}", createdCompany.getId())
                .header("Authorization", "Bearer " + intruderToken)
                .contentType(MediaType.APPLICATION_JSON)
                .body(CompanyDTO.builder().name("HijackedCorp").industry("FinTech").build())
                .exchange((req, res) -> res.getStatusCode().value());

        assertEquals(HttpStatus.FORBIDDEN.value(), updateStatus);
    }

    private String registerAndGetToken(String username, Role role) {
        AuthResponse response = restClient.post()
                .uri("/api/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .body(RegisterRequest.builder()
                        .username(username)
                        .email(username + "@example.com")
                        .password("password123")
                        .role(role)
                        .build())
                .retrieve()
                .body(AuthResponse.class);

        assertNotNull(response);
        return response.getToken();
    }
}
