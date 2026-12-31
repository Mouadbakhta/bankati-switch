-- 3D Secure simplifié : un défi OTP par autorisation en ligne (EN_ATTENTE, pending_reason OTP_REQUIRED).
-- L'OTP n'est jamais stocké en clair : seulement HMAC-SHA256("OTP|" + transactionId + "|" + otp) avec PAN_HMAC_KEY
-- (un SHA-256 simple d'un code à 6 chiffres s'inverse en un million d'essais).
-- Un renvoi remplace le code et sa date d'expiration, mais ne rend PAS les essais (3 au total par transaction).
CREATE TABLE otp_challenges (
    transaction_id  UUID        PRIMARY KEY REFERENCES authorizations (transaction_id),
    otp_hash        VARCHAR(64) NOT NULL,
    expires_at      TIMESTAMP WITH TIME ZONE NOT NULL,
    attempts_left   INTEGER     NOT NULL,
    created_at      TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at      TIMESTAMP WITH TIME ZONE NOT NULL,
    version         BIGINT      NOT NULL,
    CONSTRAINT ck_otp_attempts CHECK (attempts_left >= 0)
);

-- Boîte « SMS » simulée du porteur (lue par l'app porteur). Le texte d'un SMS d'OTP contient le code : c'est le
-- seul endroit où il existe en clair (le téléphone simulé du porteur) ; il n'est jamais journalisé.
CREATE TABLE notifications (
    id              UUID         PRIMARY KEY,
    cardholder_id   UUID         NOT NULL REFERENCES cardholders (id),
    notification_type VARCHAR(20) NOT NULL,
    transaction_id  UUID,
    message         VARCHAR(320) NOT NULL,
    sent_at         TIMESTAMP WITH TIME ZONE NOT NULL
);
CREATE INDEX ix_notifications_cardholder_date ON notifications (cardholder_id, sent_at DESC);
