package com.cartati.issuer.domain;

/**
 * Motif de blocage. TEMPORARY : blocage temporaire demandé par le porteur (déblocable).
 * LOST et STOLEN : opposition définitive (la carte ne sera jamais réactivée, il faut en émettre une nouvelle).
 */
public enum BlockReason {
    TEMPORARY, LOST, STOLEN;

    public boolean isDefinitive() {
        return this != TEMPORARY;
    }
}
