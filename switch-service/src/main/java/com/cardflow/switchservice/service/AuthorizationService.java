package com.cardflow.switchservice.service;


import com.cardflow.switchservice.dto.AuthorizationRequest;
import com.cardflow.switchservice.dto.AuthorizationResponse;
import com.cardflow.switchservice.exception.ApiException;
import com.cardflow.switchservice.exception.ErrorCode;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

@Service
public class AuthorizationService {
    public AuthorizationResponse authorize(AuthorizationRequest request){

        // will be implemented in #7 ticket

        throw new ApiException(ErrorCode.INTERNAL_ERROR, HttpStatus.SERVICE_UNAVAILABLE);
    }
}
