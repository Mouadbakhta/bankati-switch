package com.cartati.issuer.common.error;

import java.util.Map;

/** Titre français de chaque {@code code} d'erreur. */
final class ProblemTitles {

    private static final Map<String, String> TITLES = Map.ofEntries(
            // Catalogue du contrat ABC, section 10.3
            Map.entry("INVALID_REQUEST", "Requête invalide"),
            Map.entry("INVALID_AMOUNT", "Montant invalide"),
            Map.entry("INVALID_CARD", "Carte invalide"),
            Map.entry("UNSUPPORTED_CHANNEL", "Canal non supporté"),
            Map.entry("IDEMPOTENCY_KEY_MISSING", "Clé d'idempotence manquante"),
            Map.entry("IDEMPOTENCY_KEY_REUSED", "Clé d'idempotence déjà utilisée"),
            Map.entry("REQUEST_IN_PROGRESS", "Demande en cours"),
            Map.entry("ILLEGAL_TRANSITION", "Transition interdite"),
            Map.entry("REFUND_EXCEEDS_REMAINING", "Remboursement excessif"),
            Map.entry("TRANSACTION_NOT_FOUND", "Transaction inconnue"),
            Map.entry("UNAUTHENTICATED", "Non authentifié"),
            Map.entry("FORBIDDEN", "Accès refusé"),
            Map.entry("INTERNAL_ERROR", "Erreur interne"),
            // Routes du porteur et de la réconciliation
            Map.entry("PORTEUR_INCONNU", "Porteur inconnu"),
            Map.entry("PORTEUR_EXISTANT", "Porteur déjà existant"),
            Map.entry("COMPTE_INCONNU", "Compte inconnu"),
            Map.entry("COMPTE_INVALIDE", "Compte invalide"),
            Map.entry("SOLDE_INSUFFISANT", "Solde insuffisant"),
            Map.entry("PLAFOND_KYC_DEPASSE", "Plafond KYC dépassé"),
            Map.entry("PLAFONDS_INVALIDES", "Plafonds invalides"),
            Map.entry("CARTE_INCONNUE", "Carte inconnue"),
            Map.entry("CARTE_CLOSE", "Carte clôturée"),
            Map.entry("CARTE_INACTIVE", "Carte inactive"),
            Map.entry("CARTE_VIRTUELLE_INVALIDE", "Carte virtuelle invalide"),
            Map.entry("OPPOSITION_DEFINITIVE", "Opposition définitive"),
            Map.entry("OPERATION_NON_SUPPORTEE", "Opération non supportée"),
            Map.entry("PROVISIONS_EN_COURS", "Provisions en cours"),
            Map.entry("MODIFICATION_CONCURRENTE", "Modification concurrente"),
            Map.entry("REAUTHENTIFICATION_REQUISE", "Ré-authentification requise"),
            Map.entry("TOKEN_SERVICE_INDISPONIBLE", "Portefeuille indisponible"),
            Map.entry("FICHIER_INCONNU", "Fichier inconnu"),
            Map.entry("FICHIER_INVALIDE", "Fichier invalide"),
            Map.entry("RECONCILIATION_INCONNUE", "Réconciliation inconnue"),
            Map.entry("RECONCILIATION_EN_COURS", "Réconciliation en cours"),
            Map.entry("RECONCILIATION_ECHOUEE", "Réconciliation échouée"),
            Map.entry("SWITCH_INDISPONIBLE", "Switch indisponible"),
            // Erreurs de Spring MVC
            Map.entry("NOT_FOUND", "Ressource inconnue"),
            Map.entry("METHOD_NOT_ALLOWED", "Méthode non permise"),
            Map.entry("NOT_ACCEPTABLE", "Format de réponse non supporté"),
            Map.entry("UNSUPPORTED_MEDIA_TYPE", "Format de requête non supporté"));

    private ProblemTitles() {
    }

    static String of(String code) {
        return TITLES.getOrDefault(code, "Opération refusée");
    }
}
