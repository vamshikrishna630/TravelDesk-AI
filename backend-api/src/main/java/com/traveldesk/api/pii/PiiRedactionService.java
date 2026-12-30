package com.traveldesk.api.pii;

import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Centralized PII redaction engine enforcing all 7 exact SRS replacement tokens:
 * [REDACTED_PASSPORT], [REDACTED_CARD], [REDACTED_EMAIL], [REDACTED_PHONE],
 * [REDACTED_ADDRESS], [REDACTED_EMP_ID], [REDACTED_PNR].
 */
@Service
public class PiiRedactionService {

    public static final String TOKEN_PASSPORT = "[REDACTED_PASSPORT]";
    public static final String TOKEN_CARD = "[REDACTED_CARD]";
    public static final String TOKEN_EMAIL = "[REDACTED_EMAIL]";
    public static final String TOKEN_PHONE = "[REDACTED_PHONE]";
    public static final String TOKEN_ADDRESS = "[REDACTED_ADDRESS]";
    public static final String TOKEN_EMP_ID = "[REDACTED_EMP_ID]";
    public static final String TOKEN_PNR = "[REDACTED_PNR]";

    // 1. Email addresses
    private static final Pattern EMAIL_PATTERN = Pattern.compile(
            "\\b[a-zA-Z0-9._%+-]+@[a-zA-Z0-9.-]+\\.[a-zA-Z]{2,}\\b"
    );

    // 2. Payment card numbers (13-19 digits, optionally grouped by space or hyphen)
    private static final Pattern CARD_PATTERN = Pattern.compile(
            "(?<!\\d)\\d(?:[ -]?\\d){12,18}(?!\\d)"
    );

    // 3. Passport numbers: labeled or standard alphanumeric passport format (e.g., A1234567, AB123456)
    private static final Pattern PASSPORT_LABELED_PATTERN = Pattern.compile(
            "(?i)(passport(?:\\s*(?:no|num|number|id|#))?\\s*[:#-]?\\s*)([A-Z]{1,2}[0-9]{6,8})(?![A-Za-z0-9])"
    );
    private static final Pattern PASSPORT_UNLABELED_PATTERN = Pattern.compile(
            "(?<![A-Za-z0-9\\[-])([A-PR-WY][1-9][0-9]{6}|[A-Z]{2}[0-9]{7})(?![A-Za-z0-9\\]-])"
    );

    // 4. PNR / record locator codes (must be labeled or PNR-prefixed to avoid false positives on normal words)
    private static final Pattern PNR_PATTERN = Pattern.compile(
            "(?i)((?:\\bpnr\\b|record\\s+locator|booking\\s+locator)(?:\\s*(?:no|num|code|ref|#))?\\s*[:#-]?\\s*)([A-Z0-9]{5,8})(?![A-Za-z0-9])"
    );

    // 5. Employee IDs (EMP-101, EMP-2026-0042, EMP12345, or labeled employee id: E98765)
    private static final Pattern EMP_ID_LABELED_PATTERN = Pattern.compile(
            "(?i)((?:employee|emp)\\s*(?:id|ref|no|num|number|code)\\s*[:#-]?\\s*)([A-Z]{1,4}[-_]?[A-Z0-9]{2,8}(?:[-_][A-Z0-9]{1,8})?)(?![A-Za-z0-9-])"
    );
    private static final Pattern EMP_ID_PREFIX_PATTERN = Pattern.compile(
            "(?<![A-Za-z0-9\\[])\\bEMP[-_]?(?:[A-Z]{2,6}[-_])?\\d{2,8}(?:[-_]\\d{1,6})?\\b(?!\\])",
            Pattern.CASE_INSENSITIVE
    );

    // 6. Phone numbers (10-12 digits, optional +country code, preserves trailing whitespace)
    private static final Pattern PHONE_PATTERN = Pattern.compile(
            "(?<!\\d)(?:\\+?\\d{1,3}[\\s-]?)?\\d(?:[\\s-]?\\d){9,11}(?!\\d)"
    );

    // 7. Street addresses (labeled or numeric street + suffix + optional city/postal code)
    private static final Pattern ADDRESS_LABELED_PATTERN = Pattern.compile(
            "(?i)((?:home\\s+|residential\\s+|street\\s+|mailing\\s+)?address\\s*[:=-]\\s*)([^\\r\\n;.]+(?:,\\s*[^\\r\\n;.]+){0,3})"
    );
    private static final Pattern ADDRESS_STREET_PATTERN = Pattern.compile(
            "(?i)(?<!\\w)\\d{1,5}[A-Za-z]?\\s+[A-Za-z0-9.'-]+(?:\\s+[A-Za-z0-9.'-]+){0,3}\\s+"
                    + "(?:Road|Rd|Street|St|Avenue|Ave|Boulevard|Blvd|Lane|Ln|Drive|Dr|Marg|Nagar|Cross|Main|Way|Square|Sq|Plaza|Layout)\\b"
                    + "(?:,?\\s*(?:Apt|Suite|Ste|Flat|Floor|Unit|#)?\\s*[A-Za-z0-9-]+)?"
                    + "(?:,\\s*[A-Za-z][A-Za-z\\s.-]{1,30}){0,2}"
                    + "(?:[,\\s]+\\d{5,6})?"
    );

    public RedactionResult redact(String input) {
        if (input == null || input.isEmpty()) {
            return new RedactionResult(input == null ? "" : "", List.of(), 0, false);
        }

        String current = input;
        Set<String> detectedTypes = new LinkedHashSet<>();
        int count = 0;

        // 1. Emails
        Replacement emailRes = replaceAll(current, EMAIL_PATTERN, TOKEN_EMAIL);
        current = emailRes.text();
        if (emailRes.count() > 0) {
            detectedTypes.add(TOKEN_EMAIL);
            count += emailRes.count();
        }

        // 2. Payment Cards (before phone so 16-digit cards aren't partially eaten as phone)
        Replacement cardRes = replaceAll(current, CARD_PATTERN, TOKEN_CARD);
        current = cardRes.text();
        if (cardRes.count() > 0) {
            detectedTypes.add(TOKEN_CARD);
            count += cardRes.count();
        }

        // 3. Passports (labeled first, then unlabeled)
        Replacement passportLabeled = replaceGroup2(current, PASSPORT_LABELED_PATTERN, TOKEN_PASSPORT);
        current = passportLabeled.text();
        if (passportLabeled.count() > 0) {
            detectedTypes.add(TOKEN_PASSPORT);
            count += passportLabeled.count();
        }
        Replacement passportUnlabeled = replaceGroup1PreservingRest(current, PASSPORT_UNLABELED_PATTERN, TOKEN_PASSPORT);
        current = passportUnlabeled.text();
        if (passportUnlabeled.count() > 0) {
            detectedTypes.add(TOKEN_PASSPORT);
            count += passportUnlabeled.count();
        }

        // 4. PNR / record locators
        Replacement pnrRes = replaceGroup2(current, PNR_PATTERN, TOKEN_PNR);
        current = pnrRes.text();
        if (pnrRes.count() > 0) {
            detectedTypes.add(TOKEN_PNR);
            count += pnrRes.count();
        }

        // 5. Employee IDs (labeled first, then prefix)
        Replacement empLabeled = replaceGroup2(current, EMP_ID_LABELED_PATTERN, TOKEN_EMP_ID);
        current = empLabeled.text();
        if (empLabeled.count() > 0) {
            detectedTypes.add(TOKEN_EMP_ID);
            count += empLabeled.count();
        }
        Replacement empPrefix = replaceAll(current, EMP_ID_PREFIX_PATTERN, TOKEN_EMP_ID);
        current = empPrefix.text();
        if (empPrefix.count() > 0) {
            detectedTypes.add(TOKEN_EMP_ID);
            count += empPrefix.count();
        }

        // 6. Phone numbers
        Replacement phoneRes = replaceAll(current, PHONE_PATTERN, TOKEN_PHONE);
        current = phoneRes.text();
        if (phoneRes.count() > 0) {
            detectedTypes.add(TOKEN_PHONE);
            count += phoneRes.count();
        }

        // 7. Street addresses (labeled first, then unlabeled street pattern)
        Replacement addrLabeled = replaceGroup2(current, ADDRESS_LABELED_PATTERN, TOKEN_ADDRESS);
        current = addrLabeled.text();
        if (addrLabeled.count() > 0) {
            detectedTypes.add(TOKEN_ADDRESS);
            count += addrLabeled.count();
        }
        Replacement addrStreet = replaceAll(current, ADDRESS_STREET_PATTERN, TOKEN_ADDRESS);
        current = addrStreet.text();
        if (addrStreet.count() > 0) {
            detectedTypes.add(TOKEN_ADDRESS);
            count += addrStreet.count();
        }

        return new RedactionResult(current, new ArrayList<>(detectedTypes), count, count > 0);
    }

    public Map<String, Object> redactMap(Map<String, Object> source) {
        if (source == null || source.isEmpty()) {
            return Map.of();
        }
        Map<String, Object> sanitized = new LinkedHashMap<>();
        for (Map.Entry<String, Object> entry : source.entrySet()) {
            sanitized.put(entry.getKey(), redactValue(entry.getValue()));
        }
        return sanitized;
    }

    @SuppressWarnings("unchecked")
    private Object redactValue(Object value) {
        if (value instanceof String s) {
            return redact(s).redactedText();
        }
        if (value instanceof Map<?, ?> m) {
            return redactMap((Map<String, Object>) m);
        }
        if (value instanceof List<?> list) {
            return list.stream().map(this::redactValue).toList();
        }
        return value;
    }

    private Replacement replaceAll(String input, Pattern pattern, String token) {
        Matcher matcher = pattern.matcher(input);
        StringBuffer sb = new StringBuffer();
        int count = 0;
        while (matcher.find()) {
            if (matcher.group().startsWith("[REDACTED_")) {
                continue;
            }
            matcher.appendReplacement(sb, Matcher.quoteReplacement(token));
            count++;
        }
        matcher.appendTail(sb);
        return new Replacement(sb.toString(), count);
    }

    private Replacement replaceGroup2(String input, Pattern pattern, String token) {
        Matcher matcher = pattern.matcher(input);
        StringBuffer sb = new StringBuffer();
        int count = 0;
        while (matcher.find()) {
            String value = matcher.group(2);
            if (value.startsWith("[REDACTED_")) {
                continue;
            }
            String replacement = matcher.group(1) + token;
            matcher.appendReplacement(sb, Matcher.quoteReplacement(replacement));
            count++;
        }
        matcher.appendTail(sb);
        return new Replacement(sb.toString(), count);
    }

    private Replacement replaceGroup1PreservingRest(String input, Pattern pattern, String token) {
        Matcher matcher = pattern.matcher(input);
        StringBuffer sb = new StringBuffer();
        int count = 0;
        while (matcher.find()) {
            String matched = matcher.group(1);
            if (matched.startsWith("[REDACTED_") || isInsideRedactedToken(input, matcher.start())) {
                continue;
            }
            matcher.appendReplacement(sb, Matcher.quoteReplacement(token));
            count++;
        }
        matcher.appendTail(sb);
        return new Replacement(sb.toString(), count);
    }

    private boolean isInsideRedactedToken(String input, int index) {
        int openBracket = input.lastIndexOf('[', index);
        if (openBracket < 0) {
            return false;
        }
        int closeBracket = input.indexOf(']', openBracket);
        return closeBracket > index && input.substring(openBracket, Math.min(openBracket + 10, input.length())).startsWith("[REDACTED_");
    }

    private record Replacement(String text, int count) {
    }

    public record RedactionResult(
            String redactedText,
            List<String> detectedTokens,
            int redactionCount,
            boolean hasPii
    ) {
    }
}
