-- Opérations du porteur (CFL-84) : autorisations d'un compte, de la plus récente à la plus ancienne
CREATE INDEX ix_authorizations_account_date ON authorizations (account_id, created_at);
