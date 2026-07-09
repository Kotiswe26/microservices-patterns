package com.key.authservice.repository;

import com.key.authservice.entity.AuthUser;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

/**
 * Spring Data JPA repository for {@link AuthUser} records.
 * <p>
 * Provides database access for login ({@link #findByUsername}) and user creation
 * ({@link org.springframework.data.repository.CrudRepository#save}).
 */
public interface AuthUserRepository extends JpaRepository<AuthUser, Long> {

    /**
     * Looks up a user by login name. Used during token issuance and duplicate checks
     * on {@code POST /internal/users}.
     *
     * @param username the unique login name to search for
     * @return the matching {@link AuthUser}, or empty if not found
     */
    Optional<AuthUser> findByUsername(String username);
}
