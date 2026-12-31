-- Cartes émises. Le PAN n'est JAMAIS stocké en clair :
--   pan_encrypted : AES-256-GCM (version | IV | chiffré + tag), clé PAN_ENCRYPTION_KEY, pour le relire ;
--   pan_hash      : HMAC-SHA256 (clé PAN_HMAC_KEY), pour retrouver la carte d'une autorisation sans déchiffrer ;
--   masked_pan    : affichage (BIN + 4 derniers chiffres).
-- Le CVV n'est pas stocké : seulement son HMAC (lié au PAN), pour le vérifier.
CREATE TABLE cards (
    id             UUID         PRIMARY KEY,
    account_id     UUID         NOT NULL REFERENCES accounts (id),
    cardholder_id  UUID         NOT NULL REFERENCES cardholders (id),
    card_type      VARCHAR(20)  NOT NULL,
    pan_encrypted  BYTEA        NOT NULL,
    pan_hash       VARCHAR(64)  NOT NULL,
    masked_pan     VARCHAR(19)  NOT NULL,
    cvv_hash       VARCHAR(64)  NOT NULL,
    expiry_month   INTEGER      NOT NULL,
    expiry_year    INTEGER      NOT NULL,
    status         VARCHAR(20)  NOT NULL,
    block_reason   VARCHAR(20),
    blocked_at     TIMESTAMP WITH TIME ZONE,
    -- Plafonds en centimes
    daily_limit    BIGINT       NOT NULL,
    monthly_limit  BIGINT       NOT NULL,
    created_at     TIMESTAMP WITH TIME ZONE NOT NULL,
    version        BIGINT       NOT NULL,
    CONSTRAINT uk_cards_pan_hash UNIQUE (pan_hash),
    CONSTRAINT ck_cards_expiry_month CHECK (expiry_month BETWEEN 1 AND 12),
    CONSTRAINT ck_cards_limits CHECK (daily_limit > 0 AND daily_limit <= monthly_limit)
);
CREATE INDEX ix_cards_account ON cards (account_id);
