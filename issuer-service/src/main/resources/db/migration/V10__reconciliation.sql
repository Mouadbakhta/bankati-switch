-- Réconciliation (lot L14) : chaque fichier de compensation reçu du switch est rapproché des captures et
-- remboursements de l'émetteur dont la date tombe dans la période du fichier. Une réconciliation par fichier
-- (file_id unique) : un fichier annoncé deux fois (Kafka « au moins une fois ») ou redemandé n'est traité qu'une fois.
CREATE TABLE reconciliations (
    id                    UUID         PRIMARY KEY,
    file_id               UUID         NOT NULL,
    issuer_id             VARCHAR(32)  NOT NULL,
    business_date         DATE         NOT NULL,
    sequence              INTEGER      NOT NULL,
    period_start          TIMESTAMP WITH TIME ZONE NOT NULL,
    period_end            TIMESTAMP WITH TIME ZONE NOT NULL,
    checksum              VARCHAR(64)  NOT NULL,
    -- RUNNING pendant le job, COMPLETED ensuite ; INVALID_FILE : empreinte ou totaux faux, rien rapproché
    status                VARCHAR(15)  NOT NULL,
    invalid_reason        VARCHAR(300),
    -- Contenu reçu, conservé pour l'audit et lu par l'étape de chargement du job
    content               TEXT         NOT NULL,
    file_line_count       INTEGER      NOT NULL DEFAULT 0,
    file_capture_total    BIGINT       NOT NULL DEFAULT 0,
    file_refund_total     BIGINT       NOT NULL DEFAULT 0,
    issuer_line_count     INTEGER      NOT NULL DEFAULT 0,
    issuer_capture_total  BIGINT       NOT NULL DEFAULT 0,
    issuer_refund_total   BIGINT       NOT NULL DEFAULT 0,
    matched_count         INTEGER      NOT NULL DEFAULT 0,
    discrepancy_count     INTEGER      NOT NULL DEFAULT 0,
    reconciled_at         TIMESTAMP WITH TIME ZONE,
    created_at            TIMESTAMP WITH TIME ZONE NOT NULL,
    version               BIGINT       NOT NULL,
    CONSTRAINT uk_reconciliations_file UNIQUE (file_id),
    CONSTRAINT ck_reconciliations_invalid CHECK ((status = 'INVALID_FILE') = (invalid_reason IS NOT NULL))
);
CREATE INDEX ix_reconciliations_business_date ON reconciliations (business_date, sequence);

-- Lignes D du fichier, chargées par l'étape « chunk » du job. operation_id = clé de rapprochement :
-- transactionId pour une capture, refundId pour un remboursement.
CREATE TABLE reconciliation_lines (
    reconciliation_id  UUID         NOT NULL REFERENCES reconciliations (id) ON DELETE CASCADE,
    line_type          VARCHAR(10)  NOT NULL,
    operation_id       UUID         NOT NULL,
    transaction_id     UUID         NOT NULL,
    refund_id          UUID,
    merchant_id        VARCHAR(64),
    masked_pan         VARCHAR(19),
    amount             BIGINT       NOT NULL,
    occurred_at        TIMESTAMP WITH TIME ZONE NOT NULL,
    PRIMARY KEY (reconciliation_id, line_type, operation_id)
);

-- Écarts : MANQUANT_CHEZ_EMETTEUR (ligne du fichier sans opération ici), MANQUANT_DANS_FICHIER (opération ici
-- absente du fichier), MONTANT_DIFFERENT. Montant absent du côté où l'opération manque.
CREATE TABLE reconciliation_discrepancies (
    reconciliation_id  UUID         NOT NULL REFERENCES reconciliations (id) ON DELETE CASCADE,
    line_type          VARCHAR(10)  NOT NULL,
    operation_id       UUID         NOT NULL,
    discrepancy_type   VARCHAR(30)  NOT NULL,
    transaction_id     UUID         NOT NULL,
    refund_id          UUID,
    merchant_id        VARCHAR(64),
    masked_pan         VARCHAR(19),
    file_amount        BIGINT,
    issuer_amount      BIGINT,
    PRIMARY KEY (reconciliation_id, line_type, operation_id)
);

-- Opérations de l'émetteur par date (rapprochement sur la période du fichier)
CREATE INDEX ix_authorizations_captured_at ON authorizations (captured_at) WHERE captured_at IS NOT NULL;
CREATE INDEX ix_refunds_created_at ON refunds (created_at);
