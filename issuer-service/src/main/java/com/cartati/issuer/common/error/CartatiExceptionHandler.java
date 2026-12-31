package com.cartati.issuer.common.error;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.TypeMismatchException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

import com.cartati.issuer.common.web.CorrelationContext;
import com.cartati.issuer.common.web.HasTransactionId;
import com.cartati.issuer.common.web.TransactionContext;
import com.fasterxml.jackson.databind.JsonMappingException;

/**
 * Base des gestionnaires d'erreurs : chaque réponse est un ProblemDetail avec un {@code code} stable (contrat ABC,
 * section 10). Les valeurs reçues ne sont jamais recopiées dans la réponse : ce peut être un PAN, un CVV ou un OTP.
 */
public abstract class CartatiExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(CartatiExceptionHandler.class);

    private static final String INVALID_REQUEST = "INVALID_REQUEST";
    private static final String INVALID_AMOUNT = "INVALID_AMOUNT";
    private static final String INVALID_CARD = "INVALID_CARD";
    private static final String UNSUPPORTED_CHANNEL = "UNSUPPORTED_CHANNEL";
    private static final String INTERNAL_ERROR = "INTERNAL_ERROR";
    private static final String CODE = "code";
    private static final String FIELD = "field";

    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<ProblemDetail> handleBusiness(BusinessException ex) {
        ResponseEntity.BodyBuilder response = ResponseEntity.status(ex.getStatus());
        if (ex.getRetryAfterSeconds() != null) {
            response.header(HttpHeaders.RETRY_AFTER, ex.getRetryAfterSeconds().toString());
        }
        return response.body(problem(ex.getStatus(), ex.getCode(), ex.getMessage()));
    }

    @ExceptionHandler(AuthenticationException.class)
    public ResponseEntity<ProblemDetail> handleAuthentication(AuthenticationException ex) {
        return respond(HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED", "Authentification absente ou invalide");
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ProblemDetail> handleAccessDenied(AccessDeniedException ex) {
        return respond(HttpStatus.FORBIDDEN, "FORBIDDEN", "Cette opération ne vous est pas permise");
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ProblemDetail> handleUnexpected(Exception ex) {
        log.error("Erreur inattendue", ex);
        return respond(HttpStatus.INTERNAL_SERVER_ERROR, INTERNAL_ERROR, "Erreur interne");
    }

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException ex,
                                                                  HttpHeaders headers, HttpStatusCode status,
                                                                  WebRequest request) {
        if (ex.getBindingResult().getTarget() instanceof HasTransactionId body && body.transactionId() != null) {
            TransactionContext.set(body.transactionId());
        }
        Map<String, String> errors = new LinkedHashMap<>();
        for (FieldError error : ex.getBindingResult().getFieldErrors()) {
            errors.putIfAbsent(error.getField(), error.getDefaultMessage());
        }
        String code = codeOf(errors.keySet());
        ProblemDetail problem = problem(status, code, detailOf(code));
        problem.setProperty("errors", errors);
        return createResponseEntity(problem, headers, status, request);
    }

    @Override
    protected ResponseEntity<Object> handleHandlerMethodValidationException(HandlerMethodValidationException ex,
                                                                            HttpHeaders headers, HttpStatusCode status,
                                                                            WebRequest request) {
        return createResponseEntity(problem(status, INVALID_REQUEST, detailOf(INVALID_REQUEST)), headers, status,
                request);
    }

    @Override
    protected ResponseEntity<Object> handleHttpMessageNotReadable(HttpMessageNotReadableException ex,
                                                                  HttpHeaders headers, HttpStatusCode status,
                                                                  WebRequest request) {
        Optional<String> field = fieldOf(ex);
        // Un canal absent est une demande incomplète (validation) ; un canal illisible est un canal inconnu
        String code = field.map(name -> name.equals("channel") ? UNSUPPORTED_CHANNEL : codeOf(name))
                .orElse(INVALID_REQUEST);
        ProblemDetail problem = problem(status, code, detailOf(code));
        field.ifPresent(name -> problem.setProperty(FIELD, name));
        return createResponseEntity(problem, headers, status, request);
    }

    @Override
    protected ResponseEntity<Object> handleTypeMismatch(TypeMismatchException ex, HttpHeaders headers,
                                                        HttpStatusCode status, WebRequest request) {
        ProblemDetail problem = problem(status, INVALID_REQUEST, "Paramètre de type invalide");
        if (ex instanceof MethodArgumentTypeMismatchException mismatch) {
            problem.setProperty(FIELD, mismatch.getName());
        }
        return createResponseEntity(problem, headers, status, request);
    }

    /** Erreurs de Spring MVC sans code propre (route inconnue, méthode non permise...) : code tiré du statut. */
    @Override
    protected ResponseEntity<Object> createResponseEntity(Object body, HttpHeaders headers, HttpStatusCode status,
                                                          WebRequest request) {
        if (body instanceof ProblemDetail problem
                && (problem.getProperties() == null || !problem.getProperties().containsKey(CODE))) {
            describe(problem, defaultCode(status));
        }
        return super.createResponseEntity(body, headers, status, request);
    }

    private static String defaultCode(HttpStatusCode status) {
        if (status.is5xxServerError()) {
            return INTERNAL_ERROR;
        }
        return status.value() == HttpStatus.BAD_REQUEST.value() ? INVALID_REQUEST
                : HttpStatus.valueOf(status.value()).name();
    }

    /** Plusieurs champs faux : un seul code, le montant puis la carte d'abord. */
    private static String codeOf(Collection<String> fields) {
        List<String> codes = fields.stream().map(CartatiExceptionHandler::codeOf).toList();
        if (codes.contains(INVALID_AMOUNT)) {
            return INVALID_AMOUNT;
        }
        return codes.contains(INVALID_CARD) ? INVALID_CARD : INVALID_REQUEST;
    }

    private static String codeOf(String field) {
        if (field.equals("amount")) {
            return INVALID_AMOUNT;
        }
        if (field.startsWith("card.") || field.equals("cardRef")) {
            return INVALID_CARD;
        }
        return INVALID_REQUEST;
    }

    private static String detailOf(String code) {
        return switch (code) {
            case INVALID_AMOUNT -> "amount doit être un entier strictement positif, en centimes";
            case INVALID_CARD -> "Carte inconnue ou données de carte invalides";
            case UNSUPPORTED_CHANNEL -> "Canal attendu : POS, ECOMMERCE ou WALLET";
            default -> "La requête ne respecte pas le contrat";
        };
    }

    /** Champ JSON en cause ({@code card.expiryMonth}), si Jackson le connaît. */
    private static Optional<String> fieldOf(HttpMessageNotReadableException ex) {
        if (!(ex.getCause() instanceof JsonMappingException mapping)) {
            return Optional.empty();
        }
        List<String> names = mapping.getPath().stream().map(JsonMappingException.Reference::getFieldName)
                .filter(name -> name != null).toList();
        return names.isEmpty() ? Optional.empty() : Optional.of(String.join(".", names));
    }

    private static ResponseEntity<ProblemDetail> respond(HttpStatus status, String code, String detail) {
        return ResponseEntity.status(status).body(problem(status, code, detail));
    }

    private static ProblemDetail problem(HttpStatusCode status, String code, String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        describe(problem, code);
        return problem;
    }

    private static void describe(ProblemDetail problem, String code) {
        problem.setTitle(ProblemTitles.of(code));
        problem.setProperty(CODE, code);
        TransactionContext.current().ifPresent(id -> problem.setProperty("transactionId", id));
        CorrelationContext.current().ifPresent(id -> problem.setProperty("correlationId", id));
    }
}
