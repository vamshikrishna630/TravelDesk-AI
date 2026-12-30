package com.traveldesk.mcp;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.traveldesk.mcp.repository.BookingStatusHistoryRepository;
import com.traveldesk.mcp.repository.BookingTransactionRepository;
import com.traveldesk.mcp.repository.EscalationCaseRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class McpStreamableHttpIntegrationTest {

    @LocalServerPort
    private int port;

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private BookingTransactionRepository bookingRepository;

    @Autowired
    private BookingStatusHistoryRepository historyRepository;

    @Autowired
    private EscalationCaseRepository escalationRepository;

    @Test
    void streamableHttpEndToEnd_initializeListCreateIdempotentStatusAndEscalate() throws Exception {
        String mcpUrl = "http://localhost:" + port + "/mcp";

        // 1. Actuator health check
        ResponseEntity<String> health = restTemplate.getForEntity("http://localhost:" + port + "/actuator/health", String.class);
        assertThat(health.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(health.getBody()).contains("UP");

        // 2. MCP Initialize over Streamable HTTP
        Map<String, Object> initPayload = Map.of(
                "jsonrpc", "2.0",
                "id", 1,
                "method", "initialize",
                "params", Map.of(
                        "protocolVersion", "2025-03-26",
                        "capabilities", Map.of(),
                        "clientInfo", Map.of("name", "traveldesk-it-client", "version", "2.0.0")
                )
        );
        ResponseEntity<String> initRes = postMcp(mcpUrl, initPayload, null);
        assertThat(initRes.getStatusCode()).isEqualTo(HttpStatus.OK);
        String sessionId = initRes.getHeaders().getFirst("mcp-session-id");
        assertThat(sessionId).isNotBlank();
        JsonNode initJson = parseMcpJson(initRes.getBody());
        assertThat(initJson.path("result").path("serverInfo").path("name").asText())
                .isEqualTo("traveldesk-mcp-server-test");

        // 3. Initialized notification
        postMcp(mcpUrl, Map.of("jsonrpc", "2.0", "method", "notifications/initialized"), sessionId);

        // 4. tools/list verifies all 3 tools
        ResponseEntity<String> listRes = postMcp(mcpUrl, Map.of(
                "jsonrpc", "2.0",
                "id", 2,
                "method", "tools/list",
                "params", Map.of()
        ), sessionId);
        assertThat(listRes.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode tools = parseMcpJson(listRes.getBody()).path("result").path("tools");
        assertThat(tools.toString())
                .contains("BookingTransactionTool")
                .contains("BookingStatusTool")
                .contains("EscalationTool");

        // 5. Call BookingTransactionTool (Mysore -> Chennai)
        Map<String, Object> bookingArgs = Map.ofEntries(
                Map.entry("employeeRef", "EMP-IT-101"),
                Map.entry("itinerarySummary", "Mysore to Chennai economy flight"),
                Map.entry("origin", "Mysore"),
                Map.entry("destination", "Chennai"),
                Map.entry("travelDate", "2026-11-10"),
                Map.entry("amount", 6500.00),
                Map.entry("currency", "INR"),
                Map.entry("idempotencyKey", "it-idem-mys-maa-1"),
                Map.entry("actorRole", "EMPLOYEE"),
                Map.entry("hitlApprovalRef", "HITL-IT-1"),
                Map.entry("policyCheckStatus", "COMPLIANT")
        );
        JsonNode firstBooking = callTool(mcpUrl, sessionId, 3, "BookingTransactionTool", bookingArgs);
        String bookingRef = firstBooking.path("bookingRef").asText();
        assertThat(bookingRef).startsWith("TD-BK-");
        assertThat(firstBooking.path("idempotentReplay").asBoolean()).isFalse();

        // 6. Repeat same idempotencyKey -> returns same bookingRef, no duplicate DB row
        JsonNode replayBooking = callTool(mcpUrl, sessionId, 4, "BookingTransactionTool", bookingArgs);
        assertThat(replayBooking.path("bookingRef").asText()).isEqualTo(bookingRef);
        assertThat(replayBooking.path("idempotentReplay").asBoolean()).isTrue();
        assertThat(bookingRepository.count()).isEqualTo(1L);

        // 7. BookingStatusTool ownership check (owner allowed, other employee blocked)
        JsonNode ownerStatus = callTool(mcpUrl, sessionId, 5, "BookingStatusTool", Map.of(
                "bookingRef", bookingRef,
                "requesterRef", "EMP-IT-101",
                "requesterRole", "EMPLOYEE"
        ));
        assertThat(ownerStatus.path("authorized").asBoolean()).isTrue();
        assertThat(ownerStatus.path("status").asText()).isEqualTo("CONFIRMED");

        JsonNode otherStatus = callTool(mcpUrl, sessionId, 6, "BookingStatusTool", Map.of(
                "bookingRef", bookingRef,
                "requesterRef", "EMP-OTHER",
                "requesterRole", "EMPLOYEE"
        ));
        assertThat(otherStatus.path("authorized").asBoolean()).isFalse();
        assertThat(otherStatus.path("status").asText()).isEqualTo("FORBIDDEN");

        // 8. EscalationTool linked to booking
        JsonNode escalation = callTool(mcpUrl, sessionId, 7, "EscalationTool", Map.of(
                "bookingRef", bookingRef,
                "employeeRef", "EMP-IT-101",
                "reason", "I disagree with rejection. Escalate this booking.",
                "priority", "HIGH",
                "redactedDetails", "Employee disputed rejection; contact [REDACTED_PHONE].",
                "actorRole", "EMPLOYEE"
        ));
        assertThat(escalation.path("escalationRef").asText()).startsWith("TD-ESC-");
        assertThat(escalation.path("assignedQueue").asText()).isEqualTo("DISPUTES_QUEUE");
        assertThat(escalationRepository.count()).isEqualTo(1L);
        assertThat(historyRepository.countByBookingRef(bookingRef)).isEqualTo(2L);
    }

    private JsonNode callTool(String mcpUrl, String sessionId, int id, String name, Map<String, Object> args) throws Exception {
        ResponseEntity<String> res = postMcp(mcpUrl, Map.of(
                "jsonrpc", "2.0",
                "id", id,
                "method", "tools/call",
                "params", Map.of(
                        "name", name,
                        "arguments", args
                )
        ), sessionId);
        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode root = parseMcpJson(res.getBody());
        String text = root.path("result").path("content").get(0).path("text").asText();
        return objectMapper.readTree(text);
    }

    private ResponseEntity<String> postMcp(String mcpUrl, Map<String, Object> body, String sessionId) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setAccept(List.of(MediaType.APPLICATION_JSON, MediaType.TEXT_EVENT_STREAM));
        if (sessionId != null) {
            headers.set("mcp-session-id", sessionId);
        }
        return restTemplate.postForEntity(mcpUrl, new HttpEntity<>(body, headers), String.class);
    }

    private JsonNode parseMcpJson(String body) throws Exception {
        assertThat(body).isNotNull();
        String trimmed = body.trim();
        if (trimmed.startsWith("{")) {
            return objectMapper.readTree(trimmed);
        }
        for (String line : trimmed.split("\\R")) {
            if (line.startsWith("data:")) {
                String json = line.substring(5).trim();
                if (!json.isEmpty()) {
                    return objectMapper.readTree(json);
                }
            }
        }
        throw new IllegalStateException("Unexpected MCP response payload: " + body);
    }
}
