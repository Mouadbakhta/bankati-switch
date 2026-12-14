package com.bankati.user.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.bankati.user.domain.Role;
import com.bankati.user.domain.User;
import com.bankati.user.repository.UserRepository;

/**
 * Crée le premier administrateur au démarrage si aucun n'existe.
 * Ses identifiants viennent des variables d'environnement ADMIN_PHONE et ADMIN_PASSWORD.
 * Il devra changer son mot de passe à la première connexion.
 */
@Component
public class AdminInitializer implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminInitializer.class);

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final String adminPhone;
    private final String adminPassword;

    public AdminInitializer(UserRepository userRepository, PasswordEncoder passwordEncoder,
                            @Value("${bankati.bootstrap.admin-phone:}") String adminPhone,
                            @Value("${bankati.bootstrap.admin-password:}") String adminPassword) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.adminPhone = adminPhone;
        this.adminPassword = adminPassword;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (userRepository.existsByRole(Role.ADMIN)) {
            return;
        }
        if (adminPhone.isBlank() || adminPassword.isBlank()) {
            log.warn("Aucun administrateur en base et ADMIN_PHONE / ADMIN_PASSWORD non définis : "
                    + "personne ne pourra se connecter.");
            return;
        }
        User admin = User.create(adminPhone, "Admin", "CardFlow", null, "ADMIN-INIT",
                Role.ADMIN, passwordEncoder.encode(adminPassword), null);
        userRepository.save(admin);
        log.info("Administrateur initial créé id={}", admin.getId());
    }
}
