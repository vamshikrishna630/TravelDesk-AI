package com.traveldesk.api.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Stateless HMAC-SHA256 JWT issuer and validator with constant-time signature verification.
 * Never commits or hardcodes a production secret; generates an ephemeral CSPRNG key only when unset.
 */
@Service
public class JwtTokenService {

    private static final String HMAC_ALG = "HmacSHA256";
    private static final String JWT_HEADER_JSON = "{\"alg\":\"HS256\",\"typ\":\"JWT\"}";

    private final byte[] secretBytes;
    private final long ttlSeconds;
    private final ObjectMapper objectMapper;

    public JwtTokenService(
            @Value("${traveldesk.security.jwt-secret:}") String configuredSecret,
            @Value("${traveldesk.security.token-ttl-seconds:3600}") long ttlSeconds,
            ObjectMapper objectMapper
    ) {
        if (configuredSecret != null && !configuredSecret.isBlank()) {
            this.secretBytes = configuredSecret.trim().getBytes(StandardCharsets.UTF_8);
        } else {
            byte[] ephemeral = new byte[32];
            new SecureRandom().nextBytes(ephemeral);
            this.secretBytes = ephemeral;
        }
        this.ttlSeconds = ttlSeconds > 0 ? ttlSeconds : 3600L;
        this.objectMapper = objectMapper;
    }

    public String issueToken(AuthenticatedActor actor) {
        if (actor == null || actor.actorId() == null || actor.actorId().isBlank() || actor.role() == null) {
            throw new IllegalArgumentException("Valid actor with actorId and role is required");
        }
        try {
            long now = Instant.now().getEpochSecond();
            Map<String, Object> claims = new LinkedHashMap<>();
            claims.put("sub", actor.actorId().trim());
            claims.put("emp", actor.employeeRef() != null ? actor.employeeRef().trim() : actor.actorId().trim());
            claims.put("role", actor.role().name());
            claims.put("region", actor.region() != null && !actor.region().isBlank() ? actor.region().trim() : "INDIA");
            claims.put("iat", now);
            claims.put("exp", now + ttlSeconds);

            Base64.Encoder encoder = Base64.getUrlEncoder().withoutPadding();
            String headerB64 = encoder.encodeToString(JWT_HEADER_JSON.getBytes(StandardCharsets.UTF_8));
            String payloadB64 = encoder.encodeToString(objectMapper.writeValueAsBytes(claims));
            String signingInput = headerB64 + "." + payloadB64;
            String signatureB64 = encoder.encodeToString(sign(signingInput));
            return signingInput + "." + signatureB64;
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to issue JWT token", ex);
        }
    }

    @SuppressWarnings("unchecked")
    public AuthenticatedActor validateAndParse(String token) {
        if (token == null || token.isBlank()) {
            throw new InvalidTokenException("Token is missing");
        }
        String[] parts = token.trim().split("\\.");
        if (parts.length != 3) {
            throw new InvalidTokenException("Malformed JWT format");
        }
        String signingInput = parts[0] + "." + parts[1];
        byte[] expectedSig = sign(signingInput);
        byte[] providedSig;
        try {
            providedSig = Base64.getUrlDecoder().decode(parts[2]);
        } catch (IllegalArgumentException ex) {
            throw new InvalidTokenException("Invalid JWT signature encoding");
        }
        if (!MessageDigest.isEqual(expectedSig, providedSig)) {
            throw new InvalidTokenException("JWT signature verification failed");
        }
        try {
            byte[] payloadBytes = Base64.getUrlDecoder().decode(parts[1]);
            Map<String, Object> claims = objectMapper.readValue(payloadBytes, Map.class);
            long exp = ((Number) claims.get("exp")).longValue();
            if (Instant.now().getEpochSecond() >= exp) {
                throw new InvalidTokenException("JWT token expired");
            }
            String sub = String.valueOf(claims.get("sub"));
            String emp = claims.get("emp") != null ? String.valueOf(claims.get("emp")) : sub;
            Role role = Role.parseStrict(String.valueOf(claims.get("role")));
            String region = claims.get("region") != null ? String.valueOf(claims.get("region")) : "INDIA";
            if (sub.isBlank() || "null".equals(sub)) {
                throw new InvalidTokenException("JWT subject missing");
            }
            return new AuthenticatedActor(sub, emp, role, region);
        } catch (InvalidTokenException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new InvalidTokenException("Invalid JWT claims: " + ex.getMessage());
        }
    }

    private byte[] sign(String signingInput) {
        try {
            Mac mac = Mac.getInstance(HMAC_ALG);
            mac.init(new SecretKeySpec(secretBytes, HMAC_ALG));
            return mac.doFinal(signingInput.getBytes(StandardCharsets.UTF_8));
        } catch (Exception ex) {
            throw new IllegalStateException("HMAC signing failure", ex);
        }
    }

    public static class InvalidTokenException extends RuntimeException {
        public InvalidTokenException(String message) {
            super(message);
        }
    }
}
