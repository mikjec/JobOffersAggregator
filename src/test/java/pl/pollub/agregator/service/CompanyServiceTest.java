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
import org.springframework.security.access.AccessDeniedException;
import pl.pollub.agregator.dto.CompanyDTO;
import pl.pollub.agregator.entity.Company;
import pl.pollub.agregator.entity.Role;
import pl.pollub.agregator.entity.User;
import pl.pollub.agregator.repository.CompanyRepository;
import pl.pollub.agregator.repository.OfferRepository;
import pl.pollub.agregator.repository.UserRepository;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@Tag("unit")
@DisplayName("CompanyService Unit Tests")
class CompanyServiceTest {

    @Mock
    private CompanyRepository companyRepository;

    @Mock
    private OfferRepository offerRepository;

    @Mock
    private UserRepository userRepository;

    @InjectMocks
    private CompanyService companyService;

    private User employer;
    private User otherEmployer;
    private User admin;
    private Company activeCompany;

    @BeforeEach
    void setUp() {
        employer = User.builder().id(1L).username("employer1").role(Role.EMPLOYER).build();
        otherEmployer = User.builder().id(2L).username("employer2").role(Role.EMPLOYER).build();
        admin = User.builder().id(99L).username("admin").role(Role.ADMIN).build();
        activeCompany = Company.builder()
                .id(10L)
                .name("TechCorp")
                .industry("IT")
                .user(employer)
                .isActive(true)
                .build();
    }

    @Test
    @DisplayName("getAll should return active companies by default")
    void shouldReturnActiveCompanies() {
        when(companyRepository.findAllByIsActiveTrue()).thenReturn(List.of(activeCompany));

        List<CompanyDTO> result = companyService.getAll();

        assertEquals(1, result.size());
        assertEquals("TechCorp", result.get(0).getName());
    }

    @ParameterizedTest
    @ValueSource(longs = {0L, -1L, Long.MIN_VALUE})
    @DisplayName("getById should throw IllegalArgumentException for non-positive IDs")
    void shouldThrowExceptionForInvalidIds(long invalidId) {
        assertThrows(IllegalArgumentException.class, () -> companyService.getById(invalidId));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"   ", "\t"})
    @DisplayName("save should reject blank company names")
    void shouldRejectBlankCompanyNameOnSave(String invalidName) {
        CompanyDTO dto = CompanyDTO.builder().name(invalidName).industry("IT").build();

        assertThrows(IllegalArgumentException.class, () -> companyService.save(dto, employer));
        verify(companyRepository, never()).save(any());
    }

    @Test
    @DisplayName("save should assign current employer as owner")
    void shouldSaveCompanyForEmployer() {
        CompanyDTO dto = CompanyDTO.builder().name("ValidCorp").industry("IT").build();
        when(companyRepository.save(any(Company.class))).thenAnswer(invocation -> {
            Company savedCompany = invocation.getArgument(0);
            savedCompany.setId(100L);
            return savedCompany;
        });

        CompanyDTO saved = companyService.save(dto, employer);

        assertEquals(100L, saved.getId());
        assertEquals(employer.getId(), saved.getUserId());
    }

    @Test
    @DisplayName("update should deny non-owner employer and allow admin")
    void shouldEnforceOwnershipOnUpdate() {
        CompanyDTO dto = CompanyDTO.builder().name("UpdatedCorp").industry("Cloud").build();
        when(companyRepository.findById(10L)).thenReturn(Optional.of(activeCompany));
        when(companyRepository.save(any(Company.class))).thenAnswer(invocation -> invocation.getArgument(0));

        assertThrows(AccessDeniedException.class, () -> companyService.update(10L, dto, otherEmployer));

        Optional<CompanyDTO> updated = companyService.update(10L, dto, admin);
        assertTrue(updated.isPresent());
        assertEquals("UpdatedCorp", updated.get().getName());
    }

    @Test
    @DisplayName("softDelete and restore should toggle active flag for owner")
    void shouldSoftDeleteAndRestoreCompany() {
        when(companyRepository.findById(10L)).thenReturn(Optional.of(activeCompany));

        assertThrows(AccessDeniedException.class, () -> companyService.softDelete(10L, otherEmployer));
        assertTrue(companyService.softDelete(10L, employer));
        assertFalse(activeCompany.getIsActive());

        assertTrue(companyService.restore(10L, employer));
        assertTrue(activeCompany.getIsActive());
    }
}
