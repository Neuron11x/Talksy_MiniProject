package com.talksy.security;

import com.talksy.entity.User;
import com.talksy.exception.ResourceNotFoundException;
import com.talksy.repository.UserRepository;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;

@Component
public class CurrentUserResolver {

    private final UserRepository userRepository;

    public CurrentUserResolver(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    /**
     * Resolves the User entity from the authenticated JWT token.
     * Checks the "userId" claim first, falling back to the subject / email claim.
     */
    public User resolve(Jwt jwt) {
        if (jwt == null) {
            throw new org.springframework.security.access.AccessDeniedException("User is not authenticated");
        }

        Object userIdClaim = jwt.getClaim("userId");
        if (userIdClaim instanceof Number number) {
            return userRepository.findById(number.longValue())
                    .orElseThrow(() -> new ResourceNotFoundException("User", "id", number.longValue()));
        }

        String email = jwt.getSubject();
        if (email == null && jwt.hasClaim("email")) {
            email = jwt.getClaimAsString("email");
        }

        if (email != null && !email.isBlank()) {
            final String userEmail = email;
            return userRepository.findByEmail(userEmail)
                    .orElseThrow(() -> new ResourceNotFoundException("User", "email", userEmail));
        }

        throw new org.springframework.security.access.AccessDeniedException("Unable to resolve user from authentication token");
    }
}
