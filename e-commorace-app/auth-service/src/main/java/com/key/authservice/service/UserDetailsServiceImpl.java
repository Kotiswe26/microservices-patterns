package com.key.authservice.service;

import com.key.authservice.entity.AuthUser;
import com.key.authservice.repository.AuthUserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Bridges Spring Security with the {@code auth_users} database.
 * <p>
 * Invoked by the {@link org.springframework.security.authentication.AuthenticationManager}
 * during the OAuth2 password grant. Loads the user's BCrypt hash and roles so Spring
 * Security can validate the submitted password and build JWT claims.
 */
@Service
@RequiredArgsConstructor
public class UserDetailsServiceImpl implements UserDetailsService {

    private final AuthUserRepository authUserRepository;

    /**
     * Loads {@link UserDetails} for the given username during login.
     * <p>
     * Spring Security compares the submitted password against {@link AuthUser#getPassword()}
     * using the configured {@link org.springframework.security.crypto.password.PasswordEncoder}.
     * Roles are split from the comma-separated {@link AuthUser#getRoles()} string into
     * {@link org.springframework.security.core.GrantedAuthority} instances.
     *
     * @param username login name from the token request
     * @return a Spring Security {@link User} with encoded password and authorities
     * @throws UsernameNotFoundException if no {@link AuthUser} exists for the username
     */
    @Override
    public UserDetails loadUserByUsername(String username) throws UsernameNotFoundException {
        AuthUser authUser = authUserRepository.findByUsername(username)
                .orElseThrow(() -> new UsernameNotFoundException("User not found: " + username));

        List<SimpleGrantedAuthority> authorities = Arrays.stream(authUser.getRoles().split(","))
                .map(String::trim)
                .map(SimpleGrantedAuthority::new)
                .collect(Collectors.toList());

        return new User(authUser.getUsername(), authUser.getPassword(), authUser.getEnabled(),
                true, true, true, authorities);
    }
}
