package com.cardflow.switchservice.validation;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JsonDeserializer;
import java.io.IOException;
import java.util.UUID;

public class StrictUuidDeserializer extends JsonDeserializer<UUID> {
    @Override
    public UUID deserialize(JsonParser parser, DeserializationContext context) throws IOException {
        UUID value = parser.hasToken(JsonToken.VALUE_STRING)
                ? RequestIds.parse(parser.getText()) : null;
        if (value == null) {
            return context.reportInputMismatch(UUID.class, "UUID canonique requis");
        }
        return value;
    }
}
