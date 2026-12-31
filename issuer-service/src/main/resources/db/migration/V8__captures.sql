-- Capture (lot L13) : débit définitif d'une autorisation. Une seule capture par transaction, montant inférieur
-- ou égal au montant autorisé ; la provision est consommée (ledger CAPTURE) et le reliquat libéré (RELEASE).
-- refunded_amount : cumul des remboursements (CFL-40), jamais au-delà du capturé.
ALTER TABLE authorizations ADD COLUMN captured_amount BIGINT NOT NULL DEFAULT 0;
ALTER TABLE authorizations ADD COLUMN refunded_amount BIGINT NOT NULL DEFAULT 0;
ALTER TABLE authorizations ADD COLUMN captured_at TIMESTAMP WITH TIME ZONE;
-- Filets de sécurité : même un bug applicatif ne peut ni capturer plus que l'autorisé ni rembourser plus que le capturé
ALTER TABLE authorizations ADD CONSTRAINT ck_authorizations_captured
    CHECK (captured_amount >= 0 AND captured_amount <= amount);
ALTER TABLE authorizations ADD CONSTRAINT ck_authorizations_refunded
    CHECK (refunded_amount >= 0 AND refunded_amount <= captured_amount);
ALTER TABLE authorizations ADD CONSTRAINT ck_authorizations_capture_state
    CHECK ((status IN ('CAPTUREE', 'REMBOURSEE')) = (captured_at IS NOT NULL));
