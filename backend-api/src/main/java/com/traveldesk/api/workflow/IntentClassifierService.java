package com.traveldesk.api.workflow;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.traveldesk.api.ai.ModelRoutingService;
import com.traveldesk.api.ai.ModelRoutingService.ModelResult;
import com.traveldesk.api.ai.prompt.PromptTemplateRegistry;
import com.traveldesk.api.pii.PiiRedactionService;
import com.traveldesk.api.workflow.WorkflowModels.IntentClassificationResult;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Service;

import java.util.Locale;
import java.util.Map;

/**
 * Classifies redacted employee messages using Model B (Utility Model) and
 * the versioned intent-classification-v1.st template.
 * Fails safe to AMBIGUOUS on low confidence or malformed structured output.
 */
@Service
public class IntentClassifierService {

    public static final double MIN_ROUTING_CONFIDENCE = 0.60;

    private final PiiRedactionService piiRedactionService;
    private final PromptTemplateRegistry promptTemplateRegistry;
    private final ModelRoutingService modelRoutingService;
    private final ObjectMapper objectMapper;

    public IntentClassifierService(
            PiiRedactionService piiRedactionService,
            PromptTemplateRegistry promptTemplateRegistry,
            ModelRoutingService modelRoutingService,
            ObjectMapper objectMapper
    ) {
        this.piiRedactionService = piiRedactionService;
        this.promptTemplateRegistry = promptTemplateRegistry;
        this.modelRoutingService = modelRoutingService;
        this.objectMapper = objectMapper;
    }

    public IntentClassificationResult classify(String rawUserMessage) {
        if (rawUserMessage == null || rawUserMessage.isBlank()) {
            return ambiguousResult("Please describe what you need help with (policy question, new booking, status check, disruption, or cancellation).");
        }
        String redacted = piiRedactionService.redact(rawUserMessage).redactedText();
        Prompt prompt = promptTemplateRegistry.render(
                PromptTemplateRegistry.INTENT_CLASSIFICATION_V1,
                Map.of("redactedUserMessage", redacted)
        );
        ModelResult result = modelRoutingService.callUtility(prompt);
        return parseJsonResult(result.content());
    }

    IntentClassificationResult parseJsonResult(String rawModelOutput) {
        try {
            String cleaned = stripCodeFences(rawModelOutput);
            JsonNode root = objectMapper.readTree(cleaned);

            TravelIntent intent = parseIntent(root.path("intent").asText("AMBIGUOUS"));
            double confidence = root.path("confidence").asDouble(0.0);
            boolean outOfDomain = root.path("outOfDomain").asBoolean(false);
            boolean needsClarification = root.path("needsClarification").asBoolean(false);
            String clarificationQuestion = nullableText(root, "clarificationQuestion");

            if (confidence < MIN_ROUTING_CONFIDENCE && intent != TravelIntent.AMBIGUOUS && !outOfDomain) {
                intent = TravelIntent.AMBIGUOUS;
                needsClarification = true;
                if (clarificationQuestion == null) {
                    clarificationQuestion = "Could you clarify whether you are asking about travel policy, requesting a new booking, checking status, or cancelling an existing booking?";
                }
            }

            return new IntentClassificationResult(
                    intent,
                    Math.max(0.0, Math.min(1.0, confidence)),
                    outOfDomain,
                    needsClarification,
                    clarificationQuestion,
                    nullableText(root, "bookingRef"),
                    nullableText(root, "origin"),
                    nullableText(root, "destination"),
                    nullableText(root, "travelDate"),
                    nullableText(root, "returnDate"),
                    nullableText(root, "cancellationReason"),
                    nullableText(root, "tripType"),
                    nullableText(root, "summary")
            );
        } catch (Exception ex) {
            return ambiguousResult("I could not determine your request intent clearly. Are you asking about travel policy, requesting a new booking, checking status, or requesting a cancellation?");
        }
    }

    private IntentClassificationResult ambiguousResult(String question) {
        return new IntentClassificationResult(
                TravelIntent.AMBIGUOUS, 0.0, false, true, question,
                null, null, null, null, null, null, null, "Clarification required"
        );
    }

    private TravelIntent parseIntent(String raw) {
        if (raw == null || raw.isBlank()) {
            return TravelIntent.AMBIGUOUS;
        }
        try {
            return TravelIntent.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            return TravelIntent.AMBIGUOUS;
        }
    }

    private String nullableText(JsonNode root, String field) {
        JsonNode node = root.path(field);
        if (node.isMissingNode() || node.isNull()) {
            return null;
        }
        String text = node.asText();
        return (text == null || text.isBlank() || "null".equalsIgnoreCase(text.trim())) ? null : text.trim();
    }

    private String stripCodeFences(String raw) {
        if (raw == null) {
            return "";
        }
        String trimmed = raw.trim();
        if (trimmed.startsWith("```")) {
            int firstNewline = trimmed.indexOf('\n');
            if (firstNewline > 0) {
                trimmed = trimmed.substring(firstNewline + 1);
            }
            if (trimmed.endsWith("```")) {
                trimmed = trimmed.substring(0, trimmed.length() - 3);
            }
        }
        return trimmed.trim();
    }
}
