package com.cartati.issuer.common.transaction;

import static com.cartati.issuer.common.transaction.TransactionStatus.ANNULEE;
import static com.cartati.issuer.common.transaction.TransactionStatus.AUTORISEE;
import static com.cartati.issuer.common.transaction.TransactionStatus.CAPTUREE;
import static com.cartati.issuer.common.transaction.TransactionStatus.EN_ATTENTE;
import static com.cartati.issuer.common.transaction.TransactionStatus.REFUSEE;
import static com.cartati.issuer.common.transaction.TransactionStatus.REMBOURSEE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;
import java.util.Set;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.http.HttpStatus;

class TransactionStatusTest {

    /** Tableau des transitions du contrat ABC, section 4.1. */
    private static final Map<TransactionStatus, Set<TransactionStatus>> CONTRACT = Map.of(
            EN_ATTENTE, Set.of(AUTORISEE, REFUSEE, ANNULEE),
            AUTORISEE, Set.of(CAPTUREE, ANNULEE),
            CAPTUREE, Set.of(REMBOURSEE),
            REFUSEE, Set.of(),
            ANNULEE, Set.of(),
            REMBOURSEE, Set.of());

    @ParameterizedTest
    @EnumSource
    void only_the_transitions_of_the_contract_are_allowed(TransactionStatus from) {
        for (TransactionStatus to : TransactionStatus.values()) {
            if (CONTRACT.get(from).contains(to)) {
                assertThat(from.transitionTo(to)).isEqualTo(to);
            } else {
                assertThatThrownBy(() -> from.transitionTo(to)).as("%s → %s", from, to)
                        .isInstanceOfSatisfying(IllegalTransitionException.class, e -> {
                            assertThat(e.getCode()).isEqualTo("TRANSITION_INTERDITE");
                            assertThat(e.getStatus()).isEqualTo(HttpStatus.CONFLICT);
                        });
            }
        }
    }
}
