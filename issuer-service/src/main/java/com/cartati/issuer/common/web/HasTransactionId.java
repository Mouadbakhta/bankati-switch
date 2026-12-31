package com.cartati.issuer.common.web;

import java.util.UUID;

/** Corps de requête qui porte son transactionId : une erreur de validation peut ainsi le citer. */
public interface HasTransactionId {

    UUID transactionId();
}
