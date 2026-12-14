package com.bankati.user.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Parcours complet dans le service :
 * connexion de l'administrateur initial, changement de mot de passe obligatoire,
 * création d'un agent, puis création d'un client par cet agent.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AuthFlowIntegrationTest {

    private static final String USER_ID = "X-User-Id";
    private static final String ADMIN_PHONE = "0600000000";
    private static final String ADMIN_INITIAL_PASSWORD = "Admin-Initial-2026";
    private static final String ADMIN_NEW_PASSWORD = "Admin-Nouveau-2026";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void full_onboarding_flow() throws Exception {
        // 1. Première connexion : seul le changement de mot de passe est autorisé
        JsonNode firstLogin = login(ADMIN_PHONE, ADMIN_INITIAL_PASSWORD);
        assertThat(firstLogin.get("passwordChangeRequired").asBoolean()).isTrue();
        String adminId = firstLogin.get("userId").asText();

        mvc.perform(get("/api/users/me").header(USER_ID, adminId))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("PASSWORD_CHANGE_REQUIRED"));

        // 2. Changement de mot de passe
        changePassword(adminId, ADMIN_INITIAL_PASSWORD, ADMIN_NEW_PASSWORD);

        // 3. L'administrateur a maintenant accès à son profil
        assertThat(login(ADMIN_PHONE, ADMIN_NEW_PASSWORD).get("passwordChangeRequired").asBoolean()).isFalse();
        mvc.perform(get("/api/users/me").header(USER_ID, adminId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("ADMIN"));

        // 4. L'administrateur crée un agent
        JsonNode agent = createUser(adminId, "0612345678", "AGENT", "AA111111");
        String agentPhone = agent.get("user").get("phoneNumber").asText();
        String agentTempPassword = agent.get("temporaryPassword").asText();

        // 5. L'agent se connecte, change son mot de passe, puis crée un client
        String agentId = login(agentPhone, agentTempPassword).get("userId").asText();
        changePassword(agentId, agentTempPassword, "Agent-Nouveau-2026");

        createUser(agentId, "0698765432", "CLIENT", "BB222222");

        // 6. Un agent ne peut pas lister tous les utilisateurs
        mvc.perform(get("/api/users").header(USER_ID, agentId))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN_OPERATION"));
    }

    @Test
    void wrong_password_is_rejected_with_a_stable_error_code() throws Exception {
        mvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"phoneNumber": "0600000000", "password": "mauvais"}
                                """))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
    }

    @Test
    void request_without_user_id_is_rejected() throws Exception {
        mvc.perform(get("/api/users/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    private JsonNode login(String phone, String password) throws Exception {
        MvcResult result = mvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"phoneNumber": "%s", "password": "%s"}
                                """.formatted(phone, password)))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }

    private void changePassword(String userId, String current, String next) throws Exception {
        mvc.perform(post("/api/auth/change-password")
                        .header(USER_ID, userId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"currentPassword": "%s", "newPassword": "%s"}
                                """.formatted(current, next)))
                .andExpect(status().isNoContent());
    }

    private JsonNode createUser(String callerId, String phone, String role, String nationalId) throws Exception {
        MvcResult result = mvc.perform(post("/api/users")
                        .header(USER_ID, callerId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"phoneNumber": "%s", "firstName": "Test", "lastName": "CardFlow",
                                 "nationalId": "%s", "role": "%s"}
                                """.formatted(phone, nationalId, role)))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }
}
