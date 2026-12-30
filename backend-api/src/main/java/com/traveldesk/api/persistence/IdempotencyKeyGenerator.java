package com.traveldesk.api.persistence;

import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.util.HexFormat;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Generates and validates deterministic idempotency keys for booking operations,
 * matching the unique idempotency_key constraint in MariaDB booking_transaction.
 */
@Service
public class IdempotencyKeyGenerator {

    private static final Pattern VALID_KEY = Pattern.compile("^[A-Za-z0-9._:-]{8,128}$");

    public String deriveBookingKey(
            String employeeRef,
            String origin,
            String destination,
            LocalDate travelDate,
            BigDecimal amount,
            String currency,
            String hitlApprovalRef
    ) {
        if (isBlank(employeeRef) || isBlank(origin) || isBlank(destination) || travelDate == null || amount == null) {
            throw new IllegalArgumentException("employeeRef, origin, destination, travelDate, and amount are required");
        }
        String normalizedAmount = amount.setScale(2, RoundingMode.HALF_UP).toPlainString();
        String normalizedCurrency = isBlank(currency) ? "INR" : currency.trim().toUpperCase(Locale.ROOT);
        String approvalPart = isBlank(hitlApprovalRef) ? "NO_HITL" : hitlApprovalRef.trim();

        String canonical = String.join("|",
                employeeRef.trim().toUpperCase(Locale.ROOT),
                origin.trim().toLowerCase(Locale.ROOT),
                destination.trim().toLowerCase(Locale.ROOT),
                travelDate.toString(),
                normalizedAmount,
                normalizedCurrency,
                approvalPart
        );
        return "td-idem-" + sha256Hex(canonical).substring(0, 32);
    }

    public String validateAndNormalize(String rawKey) {
        if (isBlank(rawKey)) {
            throw new IllegalArgumentException("Idempotency key is required");
        }
        String trimmed = rawKey.trim();
        if (!VALID_KEY.matcher(trimmed).matches()) {
            throw new IllegalArgumentException("Invalid idempotency key format; expected 8-128 safe characters");
        }
        return trimmed;
    }

    public static String sha256Hex(String value) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }

    private boolean isBlank(String s) {
        return s == null || s.isBlank();
    }
}
