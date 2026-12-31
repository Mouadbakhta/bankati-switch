package com.cartati.issuer.domain;

import java.util.Objects;

import com.cartati.issuer.common.transaction.RefusalCode;

/** Refus d'une autorisation : code du contrat et précision facultative. */
public record Refusal(RefusalCode code, DeclineDetail detail) {

    public Refusal {
        Objects.requireNonNull(code, "code");
    }

    public static Refusal of(RefusalCode code) {
        return new Refusal(code, null);
    }

    public static Refusal fraud(DeclineDetail detail) {
        return new Refusal(RefusalCode.FRAUDE_SUSPECTEE, detail);
    }
}
