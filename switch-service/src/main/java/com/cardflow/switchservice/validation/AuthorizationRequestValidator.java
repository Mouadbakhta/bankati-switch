package com.cardflow.switchservice.validation;

import com.cardflow.switchservice.dto.AuthorizationRequest;
import com.cardflow.switchservice.dto.ENUM.Channel;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import java.util.Locale;
import java.util.Set;

public class AuthorizationRequestValidator
        implements ConstraintValidator<ValidAuthorization, AuthorizationRequest> {

    private static final Set<String> COUNTRIES = Set.of(Locale.getISOCountries());

    @Override
    public boolean isValid(AuthorizationRequest request, ConstraintValidatorContext context) {
        if (request == null) {
            return true; // La présence du corps est contrôlée par Spring MVC.
        }

        if (request.transactionId() != null && !RequestIds.isV4(request.transactionId())) {
            return violation(context, "transactionId", "UUID v4 requis");
        }

        if (request.merchant() != null && request.merchant().country() != null
                && !COUNTRIES.contains(request.merchant().country())) {
            context.disableDefaultConstraintViolation();
            context.buildConstraintViolationWithTemplate("Pays ISO 3166-1 alpha-2 invalide")
                    .addPropertyNode("merchant").addPropertyNode("country")
                    .addConstraintViolation();
            return false;
        }

        Channel channel = request.channel();
        if (channel == null) {
            return true; // @NotNull contrôle ce cas.
        }

        if (channel == Channel.WALLET) {
            if (request.wallet() == null || request.card() != null) {
                return violation(context, "wallet", "WALLET exige uniquement le bloc wallet");
            }
            return true;
        }

        if (request.card() == null || request.wallet() != null) {
            return violation(context, "card", "POS et ECOMMERCE exigent uniquement le bloc card");
        }

        if (channel == Channel.ECOMMERCE
                && (request.card().cvv() == null || request.card().cvv().isBlank())) {
            return violation(context, "card", "CVV requis pour ECOMMERCE");
        }

        return true;
    }

    private boolean violation(ConstraintValidatorContext context, String field, String message) {
        context.disableDefaultConstraintViolation();
        context.buildConstraintViolationWithTemplate(message)
                .addPropertyNode(field).addConstraintViolation();
        return false;
    }
}
