package com.bankati.user.web;

import java.util.UUID;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.bankati.user.dto.ChangePasswordRequest;
import com.bankati.user.dto.LoginRequest;
import com.bankati.user.dto.LoginResponse;
import com.bankati.user.exception.UnauthenticatedException;
import com.bankati.user.security.CurrentUserProvider;
import com.bankati.user.service.AuthService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/auth")
@Tag(name = "Authentification")
public class AuthController {

    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    @PostMapping("/login")
    @Operation(summary = "Vérifier ses identifiants (numéro de téléphone et mot de passe)")
    public LoginResponse login(@Valid @RequestBody LoginRequest request) {
        return authService.login(request);
    }

    /**
     * Seul endpoint accessible avec un mot de passe provisoire : il n'utilise donc pas
     * CurrentUserProvider, qui refuse ces utilisateurs. Le mot de passe actuel est revérifié.
     */
    @PostMapping("/change-password")
    @Operation(summary = "Changer son mot de passe (obligatoire à la première connexion)")
    public ResponseEntity<Void> changePassword(
            @RequestHeader(value = CurrentUserProvider.USER_ID_HEADER, required = false) UUID userId,
            @Valid @RequestBody ChangePasswordRequest request) {
        if (userId == null) {
            throw new UnauthenticatedException();
        }
        authService.changePassword(userId, request);
        return ResponseEntity.noContent().build();
    }
}
