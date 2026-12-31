-- Carte virtuelle temporaire (L12), générée depuis l'application porteur. Elle n'a pas de solde propre : elle
-- débite son compte de financement (cards.account_id, un compte courant du porteur), donc une provision, un
-- reversal ou un remboursement arrivé après son expiration touchent ce compte.
--   virtual_usage       : SINGLE_USE (une seule autorisation accordée) ou DURATION (jusqu'à valid_until)
--   valid_until         : fin de validité à la seconde près (UTC), vérifiée dans la transaction de la provision
--   max_amount          : montant maximum cumulé sur toute la vie de la carte, en centimes
--   allowed_merchant_id : commerçant unique autorisé (facultatif)
ALTER TABLE cards ADD COLUMN virtual_usage VARCHAR(20);
ALTER TABLE cards ADD COLUMN valid_until TIMESTAMP WITH TIME ZONE;
ALTER TABLE cards ADD COLUMN max_amount BIGINT;
ALTER TABLE cards ADD COLUMN allowed_merchant_id VARCHAR(64);
ALTER TABLE cards ADD CONSTRAINT ck_cards_virtual
    CHECK ((card_type = 'VIRTUAL') = (virtual_usage IS NOT NULL AND valid_until IS NOT NULL AND max_amount IS NOT NULL));
ALTER TABLE cards ADD CONSTRAINT ck_cards_max_amount CHECK (max_amount IS NULL OR max_amount > 0);
ALTER TABLE cards ADD CONSTRAINT ck_cards_merchant CHECK (allowed_merchant_id IS NULL OR card_type = 'VIRTUAL');
