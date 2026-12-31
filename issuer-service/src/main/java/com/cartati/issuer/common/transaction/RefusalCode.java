package com.cartati.issuer.common.transaction;

/** Codes de refus que l'émetteur peut poser (contrat ABC, section 4.3). */
public enum RefusalCode {
    SOLDE_INSUFFISANT, CARTE_BLOQUEE, CARTE_EXPIREE, PLAFOND_DEPASSE, OTP_INVALIDE, FRAUDE_SUSPECTEE,
    BANQUE_INDISPONIBLE
}
