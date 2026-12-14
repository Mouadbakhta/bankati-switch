package com.bankati.user.security;

import java.util.UUID;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.bankati.user.domain.User;
import com.bankati.user.exception.AccountBlockedException;
import com.bankati.user.exception.PasswordChangeRequiredException;
import com.bankati.user.exception.UnauthenticatedException;
import com.bankati.user.repository.UserRepository;

/**
 * Identifie l'utilisateur à l'origine d'une requête.
 *
 * ATTENTION – VERSION 0, NON SÉCURISÉE.
 * L'identité est lue dans l'en-tête X-User-Id, envoyé par l'appelant lui-même :
 * n'importe qui peut donc se faire passer pour n'importe qui.
 * Ce mécanisme est volontairement provisoire : il doit être remplacé par
 * une vraie authentification, à intégrer par les équipes.
 */
@Component
public class CurrentUserProvider {

    public static final String USER_ID_HEADER = "X-User-Id";

    private final UserRepository userRepository;

    public CurrentUserProvider(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    /**
     * Retrouve l'utilisateur et vérifie qu'il peut agir :
     * compte existant, non bloqué, et mot de passe provisoire déjà changé.
     */
    @Transactional(readOnly = true)
    public AuthenticatedUser resolve(UUID userId) {
        if (userId == null) {
            throw new UnauthenticatedException();
        }
        User user = userRepository.findById(userId).orElseThrow(UnauthenticatedException::new);
        if (user.isBlocked()) {
            throw new AccountBlockedException();
        }
        if (user.isMustChangePassword()) {
            throw new PasswordChangeRequiredException();
        }
        return new AuthenticatedUser(user.getId(), user.getRole());
    }
}
