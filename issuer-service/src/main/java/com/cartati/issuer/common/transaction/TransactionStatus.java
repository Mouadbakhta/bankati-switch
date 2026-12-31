package com.cartati.issuer.common.transaction;

import java.util.Set;

/** Statuts d'une transaction et transitions autorisées (contrat ABC, section 4.1). */
public enum TransactionStatus {
    EN_ATTENTE, AUTORISEE, REFUSEE, ANNULEE, CAPTUREE, REMBOURSEE;

    public boolean canTransitionTo(TransactionStatus target) {
        return allowedTargets().contains(target);
    }

    /** @return {@code target}, ou {@link IllegalTransitionException} si la transition est interdite */
    public TransactionStatus transitionTo(TransactionStatus target) {
        if (!canTransitionTo(target)) {
            throw new IllegalTransitionException(this, target);
        }
        return target;
    }

    private Set<TransactionStatus> allowedTargets() {
        return switch (this) {
            case EN_ATTENTE -> Set.of(AUTORISEE, REFUSEE, ANNULEE);
            case AUTORISEE -> Set.of(CAPTUREE, ANNULEE);
            case CAPTUREE -> Set.of(REMBOURSEE);
            case REFUSEE, ANNULEE, REMBOURSEE -> Set.of();
        };
    }
}
