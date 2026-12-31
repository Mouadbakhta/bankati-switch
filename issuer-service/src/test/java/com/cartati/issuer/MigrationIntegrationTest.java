package com.cartati.issuer;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/** Migrations V13 à V15 sur une base qui contient déjà des données (créées sous V12), dans un schéma à part. */
class MigrationIntegrationTest extends PostgresIntegrationTest {

    private static final String SCHEMA = "migration_test";

    @Test
    void existing_cards_get_a_reference_and_clear_sms_disappear() {
        DriverManagerDataSource dataSource = new DriverManagerDataSource(
                POSTGRES.getJdbcUrl() + (POSTGRES.getJdbcUrl().contains("?") ? "&" : "?") + "currentSchema=" + SCHEMA,
                POSTGRES.getUsername(), POSTGRES.getPassword());
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        Flyway.configure().dataSource(dataSource).schemas(SCHEMA).target("12").load().migrate();
        UUID cardholder = UUID.randomUUID();
        UUID account = UUID.randomUUID();
        jdbc.update("INSERT INTO cardholders (id, user_id, first_name, last_name, created_at, version) "
                + "VALUES (?, ?, 'Salma', 'Alaoui', now(), 0)", cardholder, UUID.randomUUID());
        jdbc.update("INSERT INTO accounts (id, cardholder_id, currency, available, held, created_at) "
                + "VALUES (?, ?, 'MAD', 0, 0, now())", account, cardholder);
        for (String panHash : new String[] {"a", "b"}) {
            jdbc.update("INSERT INTO cards (id, account_id, cardholder_id, card_type, pan_encrypted, pan_hash, "
                    + "masked_pan, cvv_hash, expiry_month, expiry_year, status, daily_limit, monthly_limit, created_at, "
                    + "version) VALUES (?, ?, ?, 'CLASSIC', '\\x01', ?, '453210******1236', 'c', 12, 2030, 'ACTIVE', 1, 1, "
                    + "now(), 0)", UUID.randomUUID(), account, cardholder, panHash);
        }
        UUID transactionId = UUID.randomUUID();
        jdbc.update("INSERT INTO authorizations (transaction_id, masked_pan, amount, currency, channel, merchant_id, "
                + "request_hash, status, refusal_code, requested_at, created_at, responded_at, version) VALUES "
                + "(?, '453210******1236', 100, 'MAD', 'POS', 'M-0001', 'h', 'REFUSEE', 'SOLDE_INSUFFISANT', now(), now(), "
                + "now(), 0)", transactionId);
        jdbc.update("INSERT INTO notifications (id, cardholder_id, notification_type, message, sent_at) "
                + "VALUES (?, ?, 'OTP', 'en clair', now())", UUID.randomUUID(), cardholder);

        Flyway.configure().dataSource(dataSource).schemas(SCHEMA).load().migrate();

        assertThat(jdbc.queryForList("SELECT card_ref FROM cards", String.class)).hasSize(2).doesNotHaveDuplicates()
                .allMatch(ref -> ref.matches("cr_[0-9a-f]{32}"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM notifications", Long.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM information_schema.columns WHERE table_schema = ? "
                + "AND table_name = 'notifications' AND column_name = 'message'", Long.class, SCHEMA)).isZero();
        assertThat(jdbc.queryForObject("SELECT status FROM authorizations WHERE transaction_id = ?", String.class,
                transactionId)).isEqualTo("REFUSEE");
    }
}
