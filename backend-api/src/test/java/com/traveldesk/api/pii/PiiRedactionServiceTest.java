package com.traveldesk.api.pii;

import com.traveldesk.api.pii.PiiRedactionService.RedactionResult;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class PiiRedactionServiceTest {

    private final PiiRedactionService service = new PiiRedactionService();

    @Test
    void redactsAllSevenExactSrsTokens() {
        String raw = "Employee EMP-2026-0042 with passport A1234567 and PNR: XY9Z12 "
                + "used card 4111-1111-1111-1111, email alice.smith@example.com, "
                + "phone 9898989898 and lives at 123 MG Road, Bengaluru 560001.";

        RedactionResult result = service.redact(raw);

        assertThat(result.hasPii()).isTrue();
        assertThat(result.redactionCount()).isGreaterThanOrEqualTo(7);
        assertThat(result.detectedTokens()).containsExactlyInAnyOrder(
                PiiRedactionService.TOKEN_PASSPORT,
                PiiRedactionService.TOKEN_CARD,
                PiiRedactionService.TOKEN_EMAIL,
                PiiRedactionService.TOKEN_PHONE,
                PiiRedactionService.TOKEN_ADDRESS,
                PiiRedactionService.TOKEN_EMP_ID,
                PiiRedactionService.TOKEN_PNR
        );
        assertThat(result.redactedText())
                .contains("[REDACTED_EMP_ID]")
                .contains("[REDACTED_PASSPORT]")
                .contains("[REDACTED_PNR]")
                .contains("[REDACTED_CARD]")
                .contains("[REDACTED_EMAIL]")
                .contains("[REDACTED_PHONE]")
                .contains("[REDACTED_ADDRESS]")
                .doesNotContain("EMP-2026-0042")
                .doesNotContain("A1234567")
                .doesNotContain("XY9Z12")
                .doesNotContain("4111-1111-1111-1111")
                .doesNotContain("alice.smith@example.com")
                .doesNotContain("9898989898")
                .doesNotContain("123 MG Road");
    }

    @Test
    void preservesTrailingWhitespaceDatesAndBookingRefs() {
        String input = "My phone number is 9898989898, please book TD-BK-7B46BE5C on 2026-11-10. Call +91 98765 43210 if delayed.";
        RedactionResult result = service.redact(input);

        assertThat(result.redactedText())
                .isEqualTo("My phone number is [REDACTED_PHONE], please book TD-BK-7B46BE5C on 2026-11-10. Call [REDACTED_PHONE] if delayed.");
    }

    @Test
    void handlesLabeledPassportPnrEmpIdAndAddress() {
        String input = "Passport No: Z9876543, Record Locator: 6H9KLM, Employee ID: E98765, Address: 42 Park Street, Kolkata 700016.";
        RedactionResult result = service.redact(input);

        assertThat(result.redactedText())
                .contains("[REDACTED_PASSPORT]")
                .contains("[REDACTED_PNR]")
                .contains("[REDACTED_EMP_ID]")
                .contains("[REDACTED_ADDRESS]")
                .doesNotContain("Z9876543")
                .doesNotContain("6H9KLM")
                .doesNotContain("E98765")
                .doesNotContain("42 Park Street");
    }

    @Test
    void isIdempotentAndDoesNotDoubleRedact() {
        String raw = "Email test@corp.com, phone 9898989898, passport K1234567, EMP-101, PNR ABC123, card 4532 0151 1283 0366, 10 Main Street, Mysuru 570001";
        RedactionResult first = service.redact(raw);
        RedactionResult second = service.redact(first.redactedText());

        assertThat(second.redactedText()).isEqualTo(first.redactedText());
        assertThat(second.hasPii()).isFalse();
        assertThat(second.redactionCount()).isZero();
    }

    @Test
    void handlesEmptyNullCleanTextAndNestedMaps() {
        assertThat(service.redact(null).redactedText()).isEmpty();
        assertThat(service.redact("").hasPii()).isFalse();
        assertThat(service.redact("What is the domestic hotel cap in India?").hasPii()).isFalse();

        Map<String, Object> scrubbed = service.redactMap(Map.of(
                "note", "email a@b.com",
                "nested", Map.of("phone", "9898989898"),
                "items", List.of("EMP-555", 42)
        ));
        assertThat(scrubbed.get("note")).isEqualTo("email [REDACTED_EMAIL]");
        assertThat(((Map<?, ?>) scrubbed.get("nested")).get("phone")).isEqualTo("[REDACTED_PHONE]");
        assertThat(scrubbed.get("items")).isEqualTo(List.of("[REDACTED_EMP_ID]", 42));
        assertThat(service.redactMap(null)).isEmpty();
    }
}
