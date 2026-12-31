package com.cartati.issuer.common.security;

/** Rôles du claim {@code roles} des JWT. */
public final class CartatiRoles {

    public static final String ADMIN = "ADMIN";
    public static final String AGENT = "AGENT";
    public static final String CLIENT = "CLIENT";
    /** Jeton d'un service (switch, token-service), pas d'un utilisateur. */
    public static final String SERVICE = "SERVICE";

    private CartatiRoles() {
    }
}
