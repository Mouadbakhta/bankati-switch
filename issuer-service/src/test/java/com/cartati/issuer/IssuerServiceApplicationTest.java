package com.cartati.issuer;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;

/** Démarrage complet sur PostgreSQL : Flyway, validation du schéma, sécurité de commons, Swagger. */
class IssuerServiceApplicationTest extends PostgresIntegrationTest {

    @Autowired
    private MockMvc mvc;

    @Test
    void health_and_api_docs_are_public() throws Exception {
        mvc.perform(get("/actuator/health")).andExpect(status().isOk());
        mvc.perform(get("/v3/api-docs")).andExpect(status().isOk())
                .andExpect(jsonPath("$.info.title").value("CARTATI - Issuer Service"));
    }

    @Test
    void api_requires_a_jwt() throws Exception {
        mvc.perform(get("/api/issuer/anything"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    @Test
    void jwt_without_role_is_refused() throws Exception {
        mvc.perform(get("/api/issuer/anything").with(jwt()))
                .andExpect(status().isForbidden());
    }

    @Test
    void unknown_route_with_a_valid_role_is_a_404_problem() throws Exception {
        mvc.perform(get("/api/issuer/anything")
                        .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_AGENT"))))
                .andExpect(status().isNotFound());
    }
}
