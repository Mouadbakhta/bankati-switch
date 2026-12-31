-- Remboursements (lot L13) : un par refundId (clé primaire = idempotence), généré par l'acquéreur. La réponse
-- envoyée au switch est reconstruite depuis cette ligne (total remboursé et statut au moment du remboursement).
CREATE TABLE refunds (
    refund_id         UUID         PRIMARY KEY,
    transaction_id    UUID         NOT NULL REFERENCES authorizations (transaction_id),
    -- Compte réellement crédité (compte de la carte, de financement, ou de remboursement d'une prépayée close)
    account_id        UUID         NOT NULL REFERENCES accounts (id),
    amount            BIGINT       NOT NULL,
    refunded_total    BIGINT       NOT NULL,
    status_after      VARCHAR(20)  NOT NULL,
    credited_account  VARCHAR(20)  NOT NULL,
    created_at        TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT ck_refunds_amount CHECK (amount > 0 AND refunded_total >= amount)
);
CREATE INDEX ix_refunds_transaction ON refunds (transaction_id, created_at);
