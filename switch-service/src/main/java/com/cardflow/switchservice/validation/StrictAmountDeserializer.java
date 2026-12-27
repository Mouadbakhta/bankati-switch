package com.cardflow.switchservice.validation;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JsonDeserializer;
import com.fasterxml.jackson.databind.JsonMappingException;

import java.io.IOException;
import java.math.BigInteger;

public class StrictAmountDeserializer extends JsonDeserializer<Long> {
    private static final BigInteger MAX = BigInteger.valueOf(Long.MAX_VALUE);

    @Override
    public Long deserialize(JsonParser parser, DeserializationContext context) throws IOException {
        if (!parser.hasToken(JsonToken.VALUE_NUMBER_INT)) {
            throw new InvalidAmountJsonException(parser);
        }
        BigInteger amount = parser.getBigIntegerValue();
        if (amount.signum() <= 0 || amount.compareTo(MAX) > 0) {
            throw new InvalidAmountJsonException(parser);
        }
        return amount.longValueExact();
    }

    // Type d'exception stable pour le mapping HTTP, sans valeur de la requête.
    public static class InvalidAmountJsonException extends JsonMappingException {
        public InvalidAmountJsonException(JsonParser parser) {
            super(parser, "Montant entier positif en centimes requis");
        }
    }
}
