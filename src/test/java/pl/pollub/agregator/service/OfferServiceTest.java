package pl.pollub.agregator.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.server.ResponseStatusException;
import pl.pollub.agregator.dto.OfferDTO;
import pl.pollub.agregator.entity.Company;
import pl.pollub.agregator.entity.Offer;
import pl.pollub.agregator.entity.Role;
import pl.pollub.agregator.entity.User;
import pl.pollub.agregator.repository.CompanyRepository;
import pl.pollub.agregator.repository.OfferRepository;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@Tag("unit")
@DisplayName("OfferService Unit Tests")
class OfferServiceTest {

    @Mock
    private OfferRepository offerRepository;

    @Mock
    private CompanyRepository companyRepository;

    @InjectMocks
    private OfferService offerService;

    private User employer;
    private User otherEmployer;
    private Company company;
    private Offer offer;

    @BeforeEach
    void setUp() {
        employer = User.builder().id(1L).username("employer1").role(Role.EMPLOYER).build();
        otherEmployer = User.builder().id(2L).username("employer2").role(Role.EMPLOYER).build();
        company = Company.builder().id(10L).name("TechCorp").user(employer).isActive(true).build();
        offer = Offer.builder().id(100L).title("Java Developer").location("London").company(company).isActive(true).build();
    }

    @Test
    @DisplayName("getAll should filter active offers by companyId when provided")
    void shouldGetAllOffersAndFilterByCompanyId() {
        when(offerRepository.findAllByIsActiveTrue()).thenReturn(List.of(offer));
        when(offerRepository.findAllByCompanyIdAndIsActiveTrue(10L)).thenReturn(List.of(offer));

        List<OfferDTO> activeOffers = offerService.getAll();
        List<OfferDTO> companyOffers = offerService.getAll(false, 10L);

        assertEquals(1, activeOffers.size());
        assertEquals(100L, activeOffers.get(0).getId());
        assertEquals(1, companyOffers.size());
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"   ", "\n"})
    @DisplayName("searchByLocation should throw IllegalArgumentException for blank location")
    void shouldRejectBlankLocationInSearch(String invalidLocation) {
        assertThrows(IllegalArgumentException.class, () -> offerService.searchByLocation(invalidLocation));
    }

    @Test
    @DisplayName("searchByLocation should trim query and return matching offers")
    void shouldTrimLocationAndReturnOffers() {
        when(offerRepository.findAllByLocationContainingIgnoreCaseAndIsActiveTrue("London"))
                .thenReturn(List.of(offer));

        List<OfferDTO> results = offerService.searchByLocation("  London  ");

        assertEquals(1, results.size());
        assertEquals("London", results.get(0).getLocation());
    }

    @Test
    @DisplayName("save should validate companyId presence and existence")
    void shouldValidateCompanyOnSave() {
        OfferDTO withoutCompany = OfferDTO.builder().title("Java Dev").location("Remote").companyId(null).build();
        OfferDTO missingCompany = OfferDTO.builder().title("Java Dev").location("Remote").companyId(999L).build();
        when(companyRepository.findById(999L)).thenReturn(Optional.empty());

        ResponseStatusException badRequest = assertThrows(ResponseStatusException.class,
                () -> offerService.save(withoutCompany, employer));
        ResponseStatusException notFound = assertThrows(ResponseStatusException.class,
                () -> offerService.save(missingCompany, employer));

        assertEquals(HttpStatus.BAD_REQUEST, badRequest.getStatusCode());
        assertEquals(HttpStatus.NOT_FOUND, notFound.getStatusCode());
    }

    @Test
    @DisplayName("save and softDelete should deny employer modifying another employer's company")
    void shouldEnforceOwnershipOnSaveAndDelete() {
        OfferDTO dto = OfferDTO.builder().title("Java Dev").location("Remote").companyId(10L).build();
        when(companyRepository.findById(10L)).thenReturn(Optional.of(company));
        when(offerRepository.findById(100L)).thenReturn(Optional.of(offer));

        assertThrows(AccessDeniedException.class, () -> offerService.save(dto, otherEmployer));
        assertThrows(AccessDeniedException.class, () -> offerService.softDelete(100L, otherEmployer));
        assertTrue(offerService.softDelete(100L, employer));
        assertFalse(offer.isActive());
    }
}
