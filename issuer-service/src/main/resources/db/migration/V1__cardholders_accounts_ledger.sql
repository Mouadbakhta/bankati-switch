-- Porteurs, comptes et grand livre (ledger) de la banque émettrice.
-- Montants : BIGINT en centimes (MAD). Jamais de type décimal flottant.

CREATE TABLE cardholders (
    id            UUID         PRIMARY KEY,
    -- Utilisateur de user-service (claim sub du JWT) : un porteur par utilisateur
    user_id       UUID         NOT NULL,
    first_name    VARCHAR(100) NOT NULL,
    last_name     VARCHAR(100) NOT NULL,
    phone_number  VARCHAR(20),
    created_at    TIMESTAMP WITH TIME ZONE NOT NULL,
    created_by    UUID,
    version       BIGINT       NOT NULL,
    CONSTRAINT uk_cardholders_user UNIQUE (user_id)
);

CREATE TABLE accounts (
    id             UUID        PRIMARY KEY,
    cardholder_id  UUID        NOT NULL REFERENCES cardholders (id),
    currency       VARCHAR(3)  NOT NULL,
    -- Solde disponible et provisions posées par les autorisations. Modifiés UNIQUEMENT par des UPDATE
    -- conditionnels atomiques (AccountRepository), jamais par lire-vérifier-écrire.
    available      BIGINT      NOT NULL,
    held           BIGINT      NOT NULL,
    created_at     TIMESTAMP WITH TIME ZONE NOT NULL,
    -- Filet de sécurité : même un bug applicatif ne peut pas rendre un compte négatif
    CONSTRAINT ck_accounts_available CHECK (available >= 0),
    CONSTRAINT ck_accounts_held CHECK (held >= 0)
);
CREATE INDEX ix_accounts_cardholder ON accounts (cardholder_id);

-- Chaque mouvement de solde est inscrit ici, dans la même transaction que l'UPDATE du compte.
CREATE TABLE ledger_entries (
    id              UUID        PRIMARY KEY,
    account_id      UUID        NOT NULL REFERENCES accounts (id),
    entry_type      VARCHAR(20) NOT NULL,
    amount          BIGINT      NOT NULL,
    -- Identifiant de l'opération à l'origine du mouvement : transactionId (HOLD, RELEASE, CAPTURE),
    -- refundId (REFUND), depositId (DEPOSIT)... Clé d'idempotence : un seul mouvement par opération et par type.
    operation_id    UUID        NOT NULL,
    transaction_id  UUID,
    created_at      TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT ck_ledger_amount CHECK (amount > 0),
    CONSTRAINT uk_ledger_operation UNIQUE (operation_id, entry_type)
);
CREATE INDEX ix_ledger_account_date ON ledger_entries (account_id, created_at DESC);
