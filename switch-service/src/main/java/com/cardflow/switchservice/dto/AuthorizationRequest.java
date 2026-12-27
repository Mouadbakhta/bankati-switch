package com.cardflow.switchservice.dto;


import com.cardflow.switchservice.dto.ENUM.Channel;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;

import java.time.Instant;
import java.util.UUID;

public record AuthorizationRequest(@NotNull UUID transactionId ,
                                   @NotNull Channel channel,
                                   @NotNull @Positive Long amount,
                                   @NotBlank @Pattern(regexp = "MAD") String currency,
                                   @NotNull @Valid  MerchantDto merchant,
                                   @Valid CardDto card ,
                                   @Valid WalletDto wallet ,
                                   @NotNull Instant requestedAt
                                   ) {
}
