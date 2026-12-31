-- API du switch au format du contrat ABC v1.0
-- Nulle pour les autorisations antérieures au contrat
ALTER TABLE authorizations ADD COLUMN merchant_category_code VARCHAR(4);
ALTER TABLE authorizations ADD COLUMN decline_detail VARCHAR(40);
ALTER TABLE authorizations ADD CONSTRAINT ck_authorizations_decline_detail
    CHECK (decline_detail IS NULL OR status = 'REFUSEE');
-- operationId de la capture : identifie l'opération dans le fichier de compensation
ALTER TABLE authorizations ADD COLUMN capture_operation_id UUID;
-- Remplacée par idempotency_records.request_hash
ALTER TABLE authorizations DROP COLUMN request_hash;

ALTER TABLE refunds ADD COLUMN reason VARCHAR(255);

-- Réponses déjà données au switch (contrat, section 3.1), écrites dans la même transaction que leur effet.
-- idempotency_key : transactionId ou operationId ; pour un OTP, transactionId + HMAC du code.
-- request_hash : HMAC-SHA256 de la demande (elle peut contenir PAN, CVV ou OTP).
CREATE TABLE idempotency_records (
    operation        VARCHAR(20)  NOT NULL,
    idempotency_key  VARCHAR(101) NOT NULL,
    request_hash     VARCHAR(64)  NOT NULL,
    http_status      INTEGER      NOT NULL,
    response_body    TEXT         NOT NULL,
    created_at       TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT pk_idempotency_records PRIMARY KEY (operation, idempotency_key)
);
