package com.cardflow.switchservice.exception;

import org.springframework.http.HttpStatus;

public enum ErrorCode {
    INVALID_REQUEST(HttpStatus.BAD_REQUEST, "Requête invalide", "Le corps ou les en-têtes ne respectent pas le contrat."),
    INVALID_AMOUNT(HttpStatus.BAD_REQUEST, "Montant invalide", "amount doit être un entier positif en centimes."),
    INVALID_CARD(HttpStatus.BAD_REQUEST, "Carte invalide", "Le format de la carte est invalide."),
    UNSUPPORTED_CHANNEL(HttpStatus.BAD_REQUEST, "Canal non supporté", "Le canal doit être POS, ECOMMERCE ou WALLET."),
    IDEMPOTENCY_KEY_MISSING(HttpStatus.BAD_REQUEST, "Clé d'idempotence manquante", "L'en-tête Idempotency-Key est obligatoire."),
    INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "Erreur interne", "Le traitement est indisponible.");

    private final HttpStatus status;
    private final String title;
    private final String detail;

    ErrorCode(HttpStatus status, String title, String detail) {
        this.status = status;
        this.title = title;
        this.detail = detail;
    }

    public HttpStatus status() { return status; }
    public String title() { return title; }
    public String detail() { return detail; }
}
