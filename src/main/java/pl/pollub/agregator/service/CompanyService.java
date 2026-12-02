package pl.pollub.agregator.service;

import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pl.pollub.agregator.dto.CompanyDTO;
import pl.pollub.agregator.dto.OfferDTO;
import pl.pollub.agregator.entity.Company;
import pl.pollub.agregator.entity.Offer;
import pl.pollub.agregator.entity.Role;
import pl.pollub.agregator.entity.User;
import pl.pollub.agregator.repository.CompanyRepository;
import pl.pollub.agregator.repository.OfferRepository;
import pl.pollub.agregator.repository.UserRepository;

import java.util.List;
import java.util.Optional;

/**
 * Manages company lifecycle operations, soft-deletion, and employer ownership checks.
 */
@Service
@RequiredArgsConstructor
public class CompanyService {

    private final CompanyRepository companyRepository;
    private final OfferRepository offerRepository;
    private final UserRepository userRepository;

    @Transactional(readOnly = true)
    public List<CompanyDTO> getAll() {
        return getAll(false);
    }

    @Transactional(readOnly = true)
    public List<CompanyDTO> getAll(boolean includeInactive) {
        List<Company> companies = includeInactive
                ? companyRepository.findAll()
                : companyRepository.findAllByIsActiveTrue();

        return companies.stream()
                .map(Company::toDTO)
                .toList();
    }

    @Transactional(readOnly = true)
    public Optional<CompanyDTO> getById(Long id) {
        validateId(id);
        return companyRepository.findById(id)
                .map(Company::toDTO);
    }

    @Transactional(readOnly = true)
    public List<OfferDTO> getAllOffers(Long companyId) {
        return getAllOffers(companyId, false);
    }

    @Transactional(readOnly = true)
    public List<OfferDTO> getAllOffers(Long companyId, boolean includeInactive) {
        validateId(companyId);
        List<Offer> offers = includeInactive
                ? offerRepository.findAllByCompanyId(companyId)
                : offerRepository.findAllByCompanyIdAndIsActiveTrue(companyId);

        return offers.stream()
                .map(Offer::toDTO)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<CompanyDTO> getByUserId(Long userId) {
        validateId(userId);
        return companyRepository.findAllByUserId(userId)
                .stream()
                .map(Company::toDTO)
                .toList();
    }

    @Transactional(readOnly = true)
    public boolean existsById(Long id) {
        validateId(id);
        return companyRepository.existsById(id);
    }

    @Transactional(readOnly = true)
    public long countActive() {
        return companyRepository.countByIsActiveTrue();
    }

    @Transactional
    public CompanyDTO save(CompanyDTO dto, User currentUser) {
        validateDto(dto);
        if (currentUser == null) {
            throw new AccessDeniedException("Unauthorized: authentication is required to create a company.");
        }

        Company company = Company.fromDTO(dto);
        company.setIsActive(true);
        assignOwner(company, dto.getUserId(), currentUser, true);

        Company saved = companyRepository.save(company);
        return saved.toDTO();
    }

    @Transactional
    public Optional<CompanyDTO> update(Long id, CompanyDTO dto, User currentUser) {
        validateId(id);
        validateDto(dto);
        return companyRepository.findById(id)
                .map(company -> {
                    verifyOwnership(company, currentUser);
                    company.restoreFromSnapshot(dto);
                    company.setId(id);
                    assignOwner(company, dto.getUserId(), currentUser, false);
                    return companyRepository.save(company).toDTO();
                });
    }

    /**
     * Marks a company as inactive without removing it from the database.
     */
    @Transactional
    public boolean softDelete(Long id, User currentUser) {
        return setActiveStatus(id, false, currentUser);
    }

    @Transactional
    public boolean hardDelete(Long id, User currentUser) {
        validateId(id);
        Optional<Company> companyOpt = companyRepository.findById(id);
        if (companyOpt.isEmpty()) {
            return false;
        }
        verifyOwnership(companyOpt.get(), currentUser);
        companyRepository.deleteById(id);
        return true;
    }

    @Transactional
    public boolean restore(Long id, User currentUser) {
        return setActiveStatus(id, true, currentUser);
    }

    private boolean setActiveStatus(Long id, boolean active, User currentUser) {
        validateId(id);
        return companyRepository.findById(id)
                .map(company -> {
                    verifyOwnership(company, currentUser);
                    company.setIsActive(active);
                    companyRepository.save(company);
                    return true;
                })
                .orElse(false);
    }

    private void assignOwner(Company company, Long requestedUserId, User currentUser, boolean fallbackToCurrentUser) {
        if (currentUser.getRole() == Role.ADMIN && requestedUserId != null) {
            userRepository.findById(requestedUserId).ifPresent(company::setUser);
        } else if (fallbackToCurrentUser) {
            company.setUser(currentUser);
        }
    }

    private void validateId(Long id) {
        if (id == null || id <= 0) {
            throw new IllegalArgumentException("Company identifier must be positive, got: " + id);
        }
    }

    private void validateDto(CompanyDTO dto) {
        if (dto == null) {
            throw new IllegalArgumentException("Company data must not be null.");
        }
        if (dto.getName() == null || dto.getName().isBlank()) {
            throw new IllegalArgumentException("Company name must not be blank.");
        }
    }

    private void verifyOwnership(Company company, User currentUser) {
        if (currentUser == null) {
            throw new AccessDeniedException("Unauthorized: authentication is required.");
        }
        if (currentUser.getRole() == Role.ADMIN) {
            return;
        }
        if (!company.isOwnedBy(currentUser)) {
            throw new AccessDeniedException("User '" + currentUser.getUsername() + "' cannot modify company id=" + company.getId());
        }
    }
}
