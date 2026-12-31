-- Carte prépayée rechargeable (L12). Une prépayée a SON compte (account_type = PREPAID) : son solde est un
-- compte comme les autres, donc la provision d'une autorisation, une recharge et la clôture passent toutes par
-- des UPDATE conditionnels atomiques sur la même ligne, accompagnés d'une écriture au ledger.

-- CURRENT : compte courant du porteur · PREPAID : solde d'une carte prépayée
ALTER TABLE accounts ADD COLUMN account_type VARCHAR(20) NOT NULL DEFAULT 'CURRENT';
-- OPEN : utilisable · CLOSED : clôturé (prépayée clôturée, solde remboursé)
ALTER TABLE accounts ADD COLUMN status VARCHAR(20) NOT NULL DEFAULT 'OPEN';
-- Niveau KYC (BASIC, VERIFIED, FULL) et plafond de solde associé, en centimes : prépayée uniquement.
-- Le plafond est contrôlé par l'UPDATE de recharge (available + held + montant <= max_balance), pas par un
-- CHECK : un remboursement commerçant doit pouvoir créditer la carte même au-dessus du plafond.
ALTER TABLE accounts ADD COLUMN kyc_level VARCHAR(20);
ALTER TABLE accounts ADD COLUMN max_balance BIGINT;
ALTER TABLE accounts ADD CONSTRAINT ck_accounts_prepaid
    CHECK ((account_type = 'PREPAID') = (kyc_level IS NOT NULL AND max_balance IS NOT NULL));
-- Filet de sécurité : un compte clôturé ne garde ni argent ni provision
ALTER TABLE accounts ADD CONSTRAINT ck_accounts_closed
    CHECK (status <> 'CLOSED' OR (available = 0 AND held = 0));

-- Date de clôture (prépayée clôturée, carte virtuelle révoquée)
ALTER TABLE cards ADD COLUMN closed_at TIMESTAMP WITH TIME ZONE;
