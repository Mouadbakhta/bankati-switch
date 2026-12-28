CREATE TABLE wallet_token (
                              token VARCHAR(64) PRIMARY KEY,
                              issuer_id VARCHAR(100) NOT NULL,
                              card_ref VARCHAR(128) NOT NULL,
                              cardholder_ref VARCHAR(128) NOT NULL,

                              bin VARCHAR(6) NOT NULL
                                  CHECK (bin ~ '^[0-9]{6}$'),

    last4 VARCHAR(4) NOT NULL
        CHECK (last4 ~ '^[0-9]{4}$'),

    status VARCHAR(16) NOT NULL DEFAULT 'ACTIVE'
        CHECK (status IN ('ACTIVE', 'REVOKED', 'EXPIRED')),

    last_atc BIGINT NOT NULL DEFAULT 0
        CHECK (last_atc >= 0),

    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    expires_at TIMESTAMPTZ,
    revoked_at TIMESTAMPTZ
);

CREATE TABLE qr_payload (
                            token VARCHAR(64) NOT NULL
                                REFERENCES wallet_token(token),

                            atc BIGINT NOT NULL CHECK (atc > 0),

                            amount BIGINT NOT NULL CHECK (amount > 0),

                            currency VARCHAR(3) NOT NULL
                                CHECK (currency = 'MAD'),

                            issued_at TIMESTAMPTZ NOT NULL,
                            expires_at TIMESTAMPTZ NOT NULL,
                            consumed_at TIMESTAMPTZ,

                            PRIMARY KEY (token, atc),

                            CHECK (expires_at > issued_at)
);