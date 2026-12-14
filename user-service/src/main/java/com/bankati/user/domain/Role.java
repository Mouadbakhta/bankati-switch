package com.bankati.user.domain;

/**
 * Profils de la banque.
 * <ul>
 *   <li>ADMIN : administre la plateforme, crée les agents.</li>
 *   <li>AGENT : travaille en agence, crée les clients.</li>
 *   <li>CLIENT : porteur de carte, accède à son espace.</li>
 * </ul>
 */
public enum Role {
    ADMIN,
    AGENT,
    CLIENT
}
