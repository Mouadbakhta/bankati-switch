package com.cardflow.switchservice.exception;

import com.cardflow.switchservice.dto.AuthorizationRequest;
import com.cardflow.switchservice.filter.CorrelationIdFilter;
import com.cardflow.switchservice.validation.StrictAmountDeserializer.InvalidAmountJsonException;
import com.fasterxml.jackson.databind.JsonMappingException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.http.*;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

import java.util.List;
import java.util.UUID;

@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {
    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(
            MethodArgumentNotValidException ex, HttpHeaders headers,
            HttpStatusCode status, WebRequest request) {
        List<String> fields = ex.getBindingResult().getFieldErrors().stream()
                .map(error -> error.getField()).toList();
        if (ex.getBindingResult().getTarget() instanceof AuthorizationRequest dto
                && dto.transactionId() != null) {
            request.setAttribute(CorrelationIdFilter.TRANSACTION_ID, dto.transactionId(),
                    RequestAttributes.SCOPE_REQUEST);
            MDC.put("transactionId", dto.transactionId().toString());
        }

        ErrorCode code = fields.contains("amount") ? ErrorCode.INVALID_AMOUNT
                : fields.stream().anyMatch(GlobalExceptionHandler::isCardField)
                ? ErrorCode.INVALID_CARD : ErrorCode.INVALID_REQUEST;
        return problem(code, status, headers, request);
    }

    @Override
    protected ResponseEntity<Object> handleHttpMessageNotReadable(
            HttpMessageNotReadableException ex, HttpHeaders headers,
            HttpStatusCode status, WebRequest request) {
        ErrorCode code = ErrorCode.INVALID_REQUEST;
        for (Throwable cause = ex; cause != null; cause = cause.getCause()) {
            if (cause instanceof InvalidAmountJsonException) {
                code = ErrorCode.INVALID_AMOUNT;
                break;
            }
            if (cause instanceof JsonMappingException mapping) {
                List<String> fields = mapping.getPath().stream()
                        .map(JsonMappingException.Reference::getFieldName)
                        .filter(field -> field != null).toList();
                String path = String.join(".", fields);
                if (path.equals("amount")) {
                    code = ErrorCode.INVALID_AMOUNT;
                    break;
                }
                if (path.equals("channel")) {
                    code = ErrorCode.UNSUPPORTED_CHANNEL;
                    break;
                }
                if (isCardField(path)) {
                    code = ErrorCode.INVALID_CARD;
                    break;
                }
            }
        }
        return problem(code, status, headers, request);
    }

    @ExceptionHandler(ApiException.class)
    ResponseEntity<Object> handleApiException(ApiException ex, WebRequest request) {
        return problem(ex.code(), ex.status(), new HttpHeaders(), request);
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<Object> handleUnexpected(Exception ex, WebRequest request) {
        // Aucun message d'exception ni corps brut dans les logs ou la réponse.
        return problem(ErrorCode.INTERNAL_ERROR, HttpStatus.INTERNAL_SERVER_ERROR,
                new HttpHeaders(), request);
    }

    @Override
    protected ResponseEntity<Object> handleExceptionInternal(
            Exception ex, Object body, HttpHeaders headers, HttpStatusCode status,
            WebRequest request) {
        return problem(status.is5xxServerError() ? ErrorCode.INTERNAL_ERROR : ErrorCode.INVALID_REQUEST,
                status, headers, request);
    }

    private static boolean isCardField(String field) {
        return field.equals("card.pan") || field.equals("card.expiryMonth")
                || field.equals("card.expiryYear");
    }

    private ResponseEntity<Object> problem(
            ErrorCode code, HttpStatusCode status, HttpHeaders headers, WebRequest request) {
        ProblemDetail detail = ProblemDetail.forStatusAndDetail(status, code.detail());
        detail.setTitle(code.title());
        detail.setProperty("code", code.name());
        detail.setProperty("correlationId",
                request.getAttribute(CorrelationIdFilter.CORRELATION_ID, RequestAttributes.SCOPE_REQUEST));

        Object transactionId = request.getAttribute(
                CorrelationIdFilter.TRANSACTION_ID, RequestAttributes.SCOPE_REQUEST);
        if (transactionId instanceof UUID uuid) {
            detail.setProperty("transactionId", uuid.toString());
        }

        log.info("HTTP error code={} status={} tx={} correlationId={}",
                code, status.value(), MDC.get("transactionId"), MDC.get("correlationId"));

        HttpHeaders responseHeaders = new HttpHeaders();
        responseHeaders.putAll(headers);
        responseHeaders.setContentType(MediaType.APPLICATION_PROBLEM_JSON);
        if (status.value() == 503 && !responseHeaders.containsKey(HttpHeaders.RETRY_AFTER)) {
            responseHeaders.set(HttpHeaders.RETRY_AFTER, "1");
        }
        return new ResponseEntity<>(detail, responseHeaders, status);
    }
}
