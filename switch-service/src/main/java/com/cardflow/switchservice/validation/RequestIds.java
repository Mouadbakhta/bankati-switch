package com.cardflow.switchservice.validation;

import java.util.UUID;

public final class RequestIds {
    private RequestIds() {}

    // UUID.fromString accepte certaines formes abrégées : exiger la forme canonique.
    public static UUID parse(String raw) {
        if (raw == null || raw.length() != 36) {
            return null;
        }
        try {
            UUID uuid = UUID.fromString(raw);
            return uuid.toString().equalsIgnoreCase(raw) ? uuid : null;
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    public static boolean isV4(UUID id) {
        return id != null && id.version() == 4 && id.variant() == 2;
    }
}
