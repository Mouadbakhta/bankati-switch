package com.cardflow.switchservice.controller;

import com.cardflow.switchservice.dto.AuthorizationRequest;
import com.cardflow.switchservice.dto.AuthorizationResponse;
import com.cardflow.switchservice.exception.ApiException;
import com.cardflow.switchservice.exception.ErrorCode;
import com.cardflow.switchservice.filter.CorrelationIdFilter;
import com.cardflow.switchservice.service.AuthorizationService;
import com.cardflow.switchservice.validation.RequestIds;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;

import java.util.Collections;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/switch/authorizations")
public class AuthorizationController {
    private static final Logger log = LoggerFactory.getLogger(AuthorizationController.class);
    private final AuthorizationService authorizationService;

    public AuthorizationController(AuthorizationService authorizationService) {
        this.authorizationService = authorizationService;
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    public AuthorizationResponse authorize(@Valid @RequestBody AuthorizationRequest request,
                                           HttpServletRequest httpRequest) {
        UUID transactionId = request.transactionId();
        httpRequest.setAttribute(CorrelationIdFilter.TRANSACTION_ID, transactionId);
        MDC.put("transactionId", transactionId.toString());

        List<String> keys = Collections.list(httpRequest.getHeaders("Idempotency-Key"));
        if (keys.isEmpty() || (keys.size() == 1 && keys.getFirst().isBlank())) {
            throw new ApiException(ErrorCode.IDEMPOTENCY_KEY_MISSING);
        }
        if (keys.size() != 1 || !transactionId.equals(RequestIds.parse(keys.getFirst()))) {
            throw new ApiException(ErrorCode.INVALID_REQUEST);
        }

        if (transactionId.equals(RequestIds.parse(MDC.get("correlationId")))) {
            throw new ApiException(ErrorCode.INVALID_REQUEST);
        }

        log.info("Authorization request validated tx={} correlationId={}",
                transactionId, MDC.get("correlationId"));
        return authorizationService.authorize(request);
    }
}
