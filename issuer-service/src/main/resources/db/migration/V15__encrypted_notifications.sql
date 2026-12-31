-- Le texte d'un SMS contient l'OTP : il est maintenant chiffré (AES-256-GCM, clé PAN_ENCRYPTION_KEY). Les anciens
-- SMS simulés sont en clair et SQL n'a pas la clé pour les chiffrer : ils sont supprimés.
DELETE FROM notifications;
ALTER TABLE notifications DROP COLUMN message;
ALTER TABLE notifications ADD COLUMN message_encrypted BYTEA NOT NULL;
