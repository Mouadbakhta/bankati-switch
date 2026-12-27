package com.cardflow.switchservice.validation;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JsonDeserializer;
import java.io.IOException;
import java.time.Instant;
import java.time.format.DateTimeParseException;

public class UtcInstantDeserializer extends JsonDeserializer<Instant> {
    @Override
    public Instant deserialize(JsonParser parser, DeserializationContext context) throws IOException {
        if (parser.hasToken(JsonToken.VALUE_STRING) && parser.getText().endsWith("Z")) {
            try {
                return Instant.parse(parser.getText());
            } catch (DateTimeParseException ex) {
                // Ne jamais réutiliser le texte de l'exception dans la réponse.
            }
        }
        return context.reportInputMismatch(Instant.class, "Date ISO 8601 UTC avec Z requise");
    }
}
