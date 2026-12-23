package com.fleetflow.payments;

import com.fasterxml.jackson.databind.*;
import java.io.IOException;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import static org.springframework.http.HttpStatus.*;

@Service
public class PaymentService {

    public record Payment(
            String eventId,
            long orderId,
            long amount
    ) {}

    private final WebhookVerifier verifier;
    private final ObjectReader reader;

    public PaymentService(
            @Value("${fleetflow.webhook-secret}") String secret,
            ObjectMapper mapper) {

        verifier = secret.isBlank()
                ? null
                : new WebhookVerifier(secret);

        reader = mapper.readerFor(JsonNode.class)
                .with(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY)
                .with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    }

    public Payment validate(
            String signature,
            byte[] rawBody) {

        if (verifier == null)
            throw new ResponseStatusException(
                    SERVICE_UNAVAILABLE,
                    "Webhook unavailable"
            );

        if (!verifier.verify(signature, rawBody))
            throw new ResponseStatusException(
                    UNAUTHORIZED,
                    "Invalid webhook signature or timestamp"
            );

        JsonNode event;

        try {
            event = reader.readValue(rawBody);
        } catch (IOException e) {
            throw new ResponseStatusException(
                    BAD_REQUEST,
                    "Invalid payment JSON"
            );
        }

        String id = event.path("id").textValue();

        if (id == null || id.isBlank() ||
                !"payment.succeeded".equals(
                        event.path("type").textValue()
                ))
            throw new ResponseStatusException(
                    BAD_REQUEST,
                    "Invalid payment event"
            );

        JsonNode data = event.path("data");

        return new Payment(
                id,
                positive(data.path("order_id")),
                positive(data.path("amount"))
        );
    }

    private static long positive(JsonNode value) {

        if (!value.isIntegralNumber() ||
                !value.canConvertToLong() ||
                value.longValue() <= 0)

            throw new ResponseStatusException(
                    BAD_REQUEST,
                    "Expected a positive integer"
            );

        return value.longValue();
    }
}