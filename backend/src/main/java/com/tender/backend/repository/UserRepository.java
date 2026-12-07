package com.tender.backend.repository;

import com.tender.backend.model.User;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface UserRepository extends JpaRepository<User, Long> {
    Optional<User> findByEmailIgnoreCase(String email);

    Optional<User> findByPhoneNumber(String phoneNumber);

    List<User> findAllByNameIgnoreCase(String name);

    Optional<User> findByUsernameIgnoreCase(String username);

    long countByCreatedAtAfter(LocalDateTime createdAt);

    default Optional<User> findByIdentifier(String identifier) {
        if (identifier == null || identifier.isBlank()) {
            return Optional.empty();
        }

        String normalizedIdentifier = identifier.trim();
        Optional<User> emailMatch = findByEmailIgnoreCase(normalizedIdentifier);
        if (emailMatch.isPresent()) {
            return emailMatch;
        }

        Optional<User> usernameMatch = findByUsernameIgnoreCase(normalizedIdentifier);
        if (usernameMatch.isPresent()) {
            return usernameMatch;
        }

        List<User> nameMatches = findAllByNameIgnoreCase(normalizedIdentifier);
        return nameMatches.size() == 1 ? Optional.of(nameMatches.get(0)) : Optional.empty();
    }

    default Optional<User> findByUsername(String username) {
        return findByIdentifier(username);
    }
}
