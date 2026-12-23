package com.fleetflow.payments;

import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Clock;
import java.util.Objects;
import java.util.HexFormat;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import static java.nio.charset.StandardCharsets.UTF_8;

public final class WebhookVerifier {

    private static final Pattern HEADER =
            Pattern.compile("t=([0-9]+),v1=([a-fA-F0-9]{64})");

    private final SecretKeySpec key;

    private final Clock clock;
    private final int toleranceSeconds;

    public WebhookVerifier(String secret) {
        this(secret, Clock.systemUTC(), 300);
    }

    public WebhookVerifier(
            String secret,
            Clock clock,
            int toleranceSeconds) {

        this.clock = Objects.requireNonNull(clock);

        if (toleranceSeconds <= 0)
            throw new IllegalArgumentException(
                    "Tolerance must be positive"
            );

        this.toleranceSeconds = toleranceSeconds;

        if (secret == null || secret.isBlank())
            throw new IllegalArgumentException(
                    "Missing webhook secret"
            );

        key = new SecretKeySpec(
                secret.getBytes(UTF_8),
                "HmacSHA256"
        );
    }

    public boolean verify(String header, byte[] rawBody) {

        if (header == null || rawBody == null)
            return false;

        var fields = HEADER.matcher(header);

        if (!fields.matches() ||
                !signatureMatches(fields, rawBody))
            return false;

        long sentAt;

        try {
            sentAt = Long.parseLong(fields.group(1));
        } catch (NumberFormatException e) {
            return false;
        }

        long now = clock.instant().getEpochSecond();

        return sentAt >= now - toleranceSeconds
                && sentAt <= now + toleranceSeconds;
    }

    boolean hasValidSignature(
            String header,
            byte[] rawBody) {

        if (header == null || rawBody == null)
            return false;

        var fields = HEADER.matcher(header);

        return fields.matches()
                && signatureMatches(fields, rawBody);
    }

    private boolean signatureMatches(
            Matcher fields,
            byte[] rawBody) {

        String timestamp = fields.group(1);

        byte[] supplied =
                HexFormat.of().parseHex(fields.group(2));

        try {

            Mac mac = Mac.getInstance("HmacSHA256");

            mac.init(key);

            mac.update(
                    (timestamp + ".").getBytes(UTF_8)
            );

            byte[] expected = mac.doFinal(rawBody);

            return MessageDigest.isEqual(
                    expected,
                    supplied
            );

        } catch (GeneralSecurityException e) {

            throw new IllegalStateException(
                    "Cannot verify webhook signature", e
            );
        }
    }
}