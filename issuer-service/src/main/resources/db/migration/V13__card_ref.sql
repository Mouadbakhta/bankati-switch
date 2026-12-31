-- Référence de carte (contrat ABC, D9) : connue du token-service et du switch à la place du PAN. Aléatoire, sans
-- lien avec le PAN ni avec l'identifiant interne.
ALTER TABLE cards ADD COLUMN card_ref VARCHAR(35);
UPDATE cards SET card_ref = 'cr_' || replace(gen_random_uuid()::text, '-', '');
ALTER TABLE cards ALTER COLUMN card_ref SET NOT NULL;
ALTER TABLE cards ADD CONSTRAINT uk_cards_card_ref UNIQUE (card_ref);
