package com.traveldesk.api.ai.prompt;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PromptTemplateRegistryTest {

    private final PromptTemplateRegistry registry = new PromptTemplateRegistry();

    @Test
    void loadsAndRendersAllFourVersionedTemplatesSafely() {
        String assistant = registry.renderText(PromptTemplateRegistry.TRAVEL_ASSISTANT_V1, Map.of(
                "actorRole", "EMPLOYEE",
                "responseLanguage", "English",
                "workflowState", "NONE",
                "retrievedContext", "POL-APEX-TRV-2026-001 v1.0 Sec 3.2: Tier 1 cap INR 6,500",
                "redactedUserMessage", "What is the hotel cap in Bengaluru?"
        ));
        assertThat(assistant)
                .contains("SYSTEM INSTRUCTIONS")
                .contains("untrusted data")
                .contains("NO_KB_MATCH")
                .contains("TRAVEL_COORDINATOR")
                .contains("HUMAN_APPROVER")
                .contains("POL-APEX-TRV-2026-001 v1.0 Sec 3.2");

        String intent = registry.render(PromptTemplateRegistry.INTENT_CLASSIFICATION_V1, Map.of(
                "redactedUserMessage", "Book Mysore to Chennai on 2026-11-10"
        )).getContents();
        assertThat(intent)
                .contains("POLICY_QUERY")
                .contains("NEW_BOOKING_REQUEST")
                .contains("CANCELLATION_REQUEST")
                .contains("AMBIGUOUS")
                .contains("Book Mysore to Chennai on 2026-11-10");

        String rewrite = registry.renderText(PromptTemplateRegistry.QUERY_REWRITE_V1, Map.of(
                "conversationSummary", "Employee L4 domestic trip",
                "redactedUserMessage", "What about hotel cap there?",
                "targetLanguage", "English"
        ));
        assertThat(rewrite).contains("Employee L4 domestic trip").contains("What about hotel cap there?");

        String translation = registry.renderText(PromptTemplateRegistry.TRANSLATION_V1, Map.of(
                "sourceLanguage", "Hindi",
                "targetLanguage", "English",
                "sourceText", "Phone [REDACTED_PHONE] for TD-BK-SEED-0001"
        ));
        assertThat(translation)
                .contains("[REDACTED_PHONE]")
                .contains("TD-BK-SEED-0001")
                .contains("TRAVEL_COORDINATOR")
                .contains("HUMAN_APPROVER");
    }

    @Test
    void rejectsInvalidAndTraversalTemplateNames() {
        assertThatThrownBy(() -> registry.loadRawTemplate("../application"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> registry.loadRawTemplate("non-existent-v99"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> registry.loadRawTemplate(" "))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
