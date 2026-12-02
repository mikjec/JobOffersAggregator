package pl.pollub.agregator.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pl.pollub.agregator.dto.UserDTO;
import pl.pollub.agregator.entity.User;
import pl.pollub.agregator.repository.UserRepository;

import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class UserService {

    private final UserRepository userRepository;

    @Transactional(readOnly = true)
    public List<UserDTO> getAll() {
        return userRepository.findAll()
                .stream()
                .map(User::toDTO)
                .toList();
    }

    @Transactional(readOnly = true)
    public Optional<UserDTO> getById(Long id) {
        validateId(id);
        return userRepository.findById(id)
                .map(User::toDTO);
    }

    @Transactional
    public UserDTO save(UserDTO dto) {
        validateDto(dto);
        User user = User.fromDTO(dto);
        User saved = userRepository.save(user);
        return saved.toDTO();
    }

    @Transactional
    public Optional<UserDTO> update(Long id, UserDTO dto) {
        validateId(id);
        validateDto(dto);
        return userRepository.findById(id)
                .map(user -> {
                    user.restoreFromSnapshot(dto);
                    user.setId(id);
                    return userRepository.save(user).toDTO();
                });
    }

    @Transactional
    public boolean delete(Long id) {
        validateId(id);
        if (userRepository.existsById(id)) {
            userRepository.deleteById(id);
            return true;
        }
        return false;
    }

    private void validateId(Long id) {
        if (id == null || id <= 0) {
            throw new IllegalArgumentException("User identifier must be positive, got: " + id);
        }
    }

    private void validateDto(UserDTO dto) {
        if (dto == null) {
            throw new IllegalArgumentException("User data must not be null.");
        }
        if (dto.getUsername() == null || dto.getUsername().isBlank()) {
            throw new IllegalArgumentException("Username must not be blank.");
        }
    }
}
