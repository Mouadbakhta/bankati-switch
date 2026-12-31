-- Autorisations décidées par l'émetteur. Une ligne par transactionId (clé primaire) : c'est la contrainte
-- d'idempotence. La décision y est stockée (statut, code de refus, code d'autorisation, date) et rejouée
-- telle quelle si la même demande arrive une seconde fois.
CREATE TABLE authorizations (
    transaction_id     UUID         PRIMARY KEY,
    -- Nulles seulement pour une demande refusée par pierre tombale (aucune carte lue, aucun débit)
    card_id            UUID         REFERENCES cards (id),
    account_id         UUID         REFERENCES accounts (id),
    masked_pan         VARCHAR(19)  NOT NULL,
    amount             BIGINT       NOT NULL,
    currency           VARCHAR(3)   NOT NULL,
    channel            VARCHAR(20)  NOT NULL,
    merchant_id        VARCHAR(64)  NOT NULL,
    merchant_name      VARCHAR(120),
    merchant_country   VARCHAR(2),
    -- Empreinte SHA-256 de la demande (carte, montant, canal, commerçant) : même transactionId avec une autre
    -- demande = 409 IDEMPOTENCY_CONFLICT
    request_hash       VARCHAR(64)  NOT NULL,
    status             VARCHAR(20)  NOT NULL,
    refusal_code       VARCHAR(30),
    pending_reason     VARCHAR(30),
    authorization_code VARCHAR(6),
    requested_at       TIMESTAMP WITH TIME ZONE NOT NULL,
    created_at         TIMESTAMP WITH TIME ZONE NOT NULL,
    responded_at       TIMESTAMP WITH TIME ZONE NOT NULL,
    version            BIGINT       NOT NULL,
    CONSTRAINT ck_authorizations_amount CHECK (amount > 0),
    CONSTRAINT ck_authorizations_refusal CHECK ((status = 'REFUSEE') = (refusal_code IS NOT NULL))
);
-- Consommation des plafonds : somme des autorisations d'une carte depuis le début du jour ou du mois
CREATE INDEX ix_authorizations_card_date ON authorizations (card_id, created_at);

-- Pierre tombale : reversal reçu pour un transactionId encore inconnu (il a doublé l'autorisation).
-- Une autorisation qui arrive ensuite avec cet identifiant est refusée sans débit.
CREATE TABLE reversal_tombstones (
    transaction_id  UUID        PRIMARY KEY,
    reason          VARCHAR(30) NOT NULL,
    created_at      TIMESTAMP WITH TIME ZONE NOT NULL
);
