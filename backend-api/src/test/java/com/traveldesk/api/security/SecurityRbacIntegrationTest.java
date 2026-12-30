package com.traveldesk.api.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.traveldesk.api.persistence.BookingRecord;
import com.traveldesk.api.persistence.BookingRecordRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class SecurityRbacIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtTokenService jwtTokenService;

    @Autowired
    private BookingRecordRepository bookingRecordRepository;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void enforcesFailClosed401And403AcrossAllFiveRoles() throws Exception {
        // Health is public
        mockMvc.perform(get("/actuator/health")).andExpect(status().isOk());

        // Missing or invalid token -> 401
        mockMvc.perform(get("/api/admin/status"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.reasonCode").value("AUTH_REQUIRED"));

        mockMvc.perform(get("/api/admin/status").header("Authorization", "Bearer tampered.token.sig"))
                .andExpect(status().isUnauthorized());

        String empToken = token(Role.EMPLOYEE, "EMP-10");
        String coordToken = token(Role.TRAVEL_COORDINATOR, "COORD-10");
        String approverToken = token(Role.HUMAN_APPROVER, "APPR-10");
        String adminToken = token(Role.ADMIN, "ADMIN-10");
        String sysToken = token(Role.SYSTEM, "SYS-10");

        // Admin-only endpoint
        mockMvc.perform(get("/api/admin/status").header("Authorization", empToken)).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/admin/status").header("Authorization", coordToken)).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/admin/status").header("Authorization", approverToken)).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/admin/status").header("Authorization", sysToken)).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/admin/status").header("Authorization", adminToken)).andExpect(status().isOk());
        mockMvc.perform(get("/api/admin/ai-config").header("Authorization", empToken)).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/admin/ai-config").header("Authorization", adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.geminiApiKeyConfigured").value(false))
                .andExpect(jsonPath("$.groundedModel").value("gemini-2.5-flash"))
                .andExpect(jsonPath("$.utilityModel").value("gemini-2.5-flash-lite"))
                .andExpect(jsonPath("$.embeddingModel").value("gemini-embedding-001"))
                .andExpect(jsonPath("$.embeddingDimensions").value(384));

        // HITL endpoint (strictly HUMAN_APPROVER & ADMIN only — never TRAVEL_COORDINATOR)
        mockMvc.perform(get("/api/hitl/ping").header("Authorization", empToken)).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/hitl/ping").header("Authorization", coordToken)).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/hitl/ping").header("Authorization", sysToken)).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/hitl/ping").header("Authorization", approverToken)).andExpect(status().isOk());
        mockMvc.perform(get("/api/hitl/ping").header("Authorization", adminToken)).andExpect(status().isOk());

        // Coordinator booking approval endpoint (strictly TRAVEL_COORDINATOR & ADMIN only — never HUMAN_APPROVER)
        mockMvc.perform(get("/api/coordinator/bookings/ping").header("Authorization", empToken)).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/coordinator/bookings/ping").header("Authorization", approverToken)).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/coordinator/bookings/ping").header("Authorization", sysToken)).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/coordinator/bookings/ping").header("Authorization", coordToken)).andExpect(status().isOk());
        mockMvc.perform(get("/api/coordinator/bookings/ping").header("Authorization", adminToken)).andExpect(status().isOk());

        // System endpoint
        mockMvc.perform(get("/api/system/status").header("Authorization", empToken)).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/system/status").header("Authorization", sysToken)).andExpect(status().isOk());
        mockMvc.perform(get("/api/system/status").header("Authorization", adminToken)).andExpect(status().isOk());

        // Unmatched route fails closed even for Admin
        mockMvc.perform(get("/api/unknown-route").header("Authorization", adminToken))
                .andExpect(status().isForbidden());
    }

    @Test
    void devTokenRedactAuditAndOwnershipChecksWorkEndToEnd() throws Exception {
        // Dev token issuer works in test profile
        mockMvc.perform(post("/api/auth/dev-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "actorId", "alice",
                                "employeeRef", "EMP-OWNER-1",
                                "role", "EMPLOYEE"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token").isNotEmpty());

        String ownerToken = token(Role.EMPLOYEE, "EMP-OWNER-1");
        String otherToken = token(Role.EMPLOYEE, "EMP-OTHER-2");
        String adminToken = token(Role.ADMIN, "ADMIN-1");

        String convId = "it-conv-" + UUID.randomUUID().toString().substring(0, 8);
        String eventId = "it-evt-" + UUID.randomUUID().toString().substring(0, 8);

        // Redact + write non-overwriting audit JSON file
        mockMvc.perform(post("/ai/traveldesk/foundation/redact")
                        .header("Authorization", ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "conversationId", convId,
                                "eventId", eventId,
                                "text", "My phone is 9898989898, email a@b.com, passport A1234567."
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reasonCode").value("PII_REDACTED"))
                .andExpect(jsonPath("$.redactedText").value("My phone is [REDACTED_PHONE], email [REDACTED_EMAIL], passport [REDACTED_PASSPORT]."));

        // Duplicate eventId -> explicit 500 AUDIT_WRITE_FAILED (no overwrite, no false success)
        mockMvc.perform(post("/ai/traveldesk/foundation/redact")
                        .header("Authorization", ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "conversationId", convId,
                                "eventId", eventId,
                                "text", "overwrite attempt"
                        ))))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.reasonCode").value("AUDIT_WRITE_FAILED"));

        // Path traversal -> 400 PATH_TRAVERSAL_BLOCKED
        mockMvc.perform(post("/ai/traveldesk/foundation/redact")
                        .header("Authorization", ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "conversationId", "../ADMIN",
                                "eventId", "evt-bad",
                                "text", "traversal"
                        ))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.reasonCode").value("PATH_TRAVERSAL_BLOCKED"));

        // Audit read denied for EMPLOYEE, allowed for ADMIN
        mockMvc.perform(get("/api/audit/events/EMPLOYEE/" + convId + "/" + eventId)
                        .header("Authorization", ownerToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/audit/events/EMPLOYEE/" + convId)
                        .header("Authorization", adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.events[0]").value(eventId));
        mockMvc.perform(get("/api/audit/events/EMPLOYEE/" + convId + "/" + eventId)
                        .header("Authorization", adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.decision.reasonCode").value("PII_REDACTED"));

        // Idempotency key endpoint
        mockMvc.perform(post("/api/bookings/idempotency-key")
                        .header("Authorization", ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "employeeRef", "EMP-OWNER-1",
                                "origin", "Mysore",
                                "destination", "Chennai",
                                "travelDate", "2026-11-10",
                                "amount", 6500,
                                "currency", "INR"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.idempotencyKey").isNotEmpty());

        // Booking ownership check
        BookingRecord rec = new BookingRecord();
        rec.setBookingRef("TD-BK-SEC-1");
        rec.setIdempotencyKey("idem-sec-1");
        rec.setEmployeeRef("EMP-OWNER-1");
        rec.setItinerarySummary("BLR to MAA");
        rec.setOrigin("Bengaluru");
        rec.setDestination("Chennai");
        rec.setTravelDate(LocalDate.of(2026, 11, 10));
        rec.setAmount(new BigDecimal("5000.00"));
        bookingRecordRepository.save(rec);

        mockMvc.perform(get("/api/bookings/TD-BK-SEC-1").header("Authorization", ownerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.bookingRef").value("TD-BK-SEC-1"));
        mockMvc.perform(get("/api/bookings/TD-BK-SEC-1").header("Authorization", otherToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.reasonCode").value("RBAC_DENIED"));
        mockMvc.perform(get("/api/bookings/TD-BK-SEC-1").header("Authorization", adminToken))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/bookings/TD-BK-MISSING").header("Authorization", adminToken))
                .andExpect(status().isNotFound());
    }

    private String token(Role role, String empRef) {
        return "Bearer " + jwtTokenService.issueToken(new AuthenticatedActor(empRef.toLowerCase(), empRef, role, "INDIA"));
    }
}
