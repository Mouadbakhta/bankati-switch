package com.cardflow.switchservice.validation;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;
import java.lang.annotation.*;

@Documented
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = AuthorizationRequestValidator.class)
public @interface ValidAuthorization {
    String message() default "Demande d'autorisation incohérente";
    Class<?>[] groups() default {};
    Class<? extends Payload>[] payload() default {};
}
