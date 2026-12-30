package com.traveldesk.api.controller;

import com.traveldesk.api.ai.ModelRoutingService;
import com.traveldesk.api.audit.AuditEventRecord;
import com.traveldesk.api.audit.FileSystemTools;
import com.traveldesk.api.persistence.BookingRecord;
import com.traveldesk.api.persistence.BookingRecordRepository;
import com.traveldesk.api.persistence.IdempotencyKeyGenerator;
import com.traveldesk.api.pii.PiiRedactionService;
import com.traveldesk.api.pii.PiiRedactionService.RedactionResult;
import com.traveldesk.api.security.AuthContextService;
import com.traveldesk.api.security.AuthenticatedActor;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * M2 governance foundation endpoints demonstrating RBAC method/URL guards,
 * 7-token PII redaction, idempotency derivation, booking ownership checks,
 * and non-overwriting FileSystemTools audit logging.
 */
@RestController
public class GovernanceFoundationController {

    private final AuthContextService authContextService;
    private final PiiRedactionService piiRedactionService;
    private final FileSystemTools fileSystemTools;
    private final IdempotencyKeyGenerator idempotencyKeyGenerator;
    private final BookingRecordRepository bookingRecordRepository;
    private final ModelRoutingService modelRoutingService;

    public GovernanceFoundationController(
            AuthContextService authContextService,
            PiiRedactionService piiRedactionService,
            FileSystemTools fileSystemTools,
            IdempotencyKeyGenerator idempotencyKeyGenerator,
            BookingRecordRepository bookingRecordRepository,
            ModelRoutingService modelRoutingService
    ) {
        this.authContextService = authContextService;
        this.piiRedactionService = piiRedactionService;
        this.fileSystemTools = fileSystemTools;
        this.idempotencyKeyGenerator = idempotencyKeyGenerator;
        this.bookingRecordRepository = bookingRecordRepository;
        this.modelRoutingService = modelRoutingService;
    }

    @PostMapping("/ai/traveldesk/foundation/redact")
    @PreAuthorize("hasAnyRole('EMPLOYEE','TRAVEL_COORDINATOR','HUMAN_APPROVER','ADMIN','SYSTEM')")
    public Map<String, Object> redactAndAudit(@Valid @RequestBody RedactRequest request) {
        Instant start = Instant.now();
        AuthenticatedActor actor = authContextService.currentActor();
        String conversationId = (request.conversationId() != null && !request.conversationId().isBlank())
                ? request.conversationId().trim()
                : "conv-" + UUID.randomUUID().toString().substring(0, 8);
        String eventId = (request.eventId() != null && !request.eventId().isBlank())
                ? request.eventId().trim()
                : "evt-" + UUID.randomUUID().toString().substring(0, 8);
        String requestId = UUID.randomUUID().toString();
        String traceId = UUID.randomUUID().toString();

        RedactionResult redaction = piiRedactionService.redact(request.text());
        String reasonCode = redaction.hasPii() ? "PII_REDACTED" : "OK";
        String outputSummary = redaction.hasPii()
                ? "Input sanitized with " + redaction.redactionCount() + " PII redaction(s)."
                : "No PII detected.";

        Instant end = Instant.now();
        AuditEventRecord auditEvent = new AuditEventRecord(
                eventId,
                conversationId,
                conversationId,
                requestId,
                traceId,
                end,
                actor.employeeRef(),
                actor.role().logFolderName(),
                "PII_REDACTION_CHECK",
                redaction.redactedText(),
                outputSummary,
                "PiiRedactionService",
                new AuditEventRecord.Timing(start, end, Math.max(0L, end.toEpochMilli() - start.toEpochMilli())),
                AuditEventRecord.ModelUsage.none(),
                AuditEventRecord.RetrievalMetadata.none(),
                new AuditEventRecord.Decision(
                        redaction.hasPii() ? "SANITIZED" : "PASSED",
                        reasonCode,
                        "Pre-logging PII redaction applied."
                ),
                "SUCCESS",
                null,
                redaction.detectedTokens()
        );

        Path writtenPath = fileSystemTools.writeAuditEvent(actor.role(), auditEvent);

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("requestId", requestId);
        response.put("traceId", traceId);
        response.put("conversationId", conversationId);
        response.put("eventId", eventId);
        response.put("role", actor.role().name());
        response.put("redactedText", redaction.redactedText());
        response.put("detectedTokens", redaction.detectedTokens());
        response.put("redactionCount", redaction.redactionCount());
        response.put("reasonCode", reasonCode);
        response.put("auditFile", writtenPath.toString());
        return response;
    }

    @PostMapping("/api/bookings/idempotency-key")
    @PreAuthorize("hasAnyRole('EMPLOYEE','TRAVEL_COORDINATOR','HUMAN_APPROVER','ADMIN','SYSTEM')")
    public Map<String, Object> deriveIdempotencyKey(@Valid @RequestBody IdempotencyPreviewRequest request) {
        String key = idempotencyKeyGenerator.deriveBookingKey(
                request.employeeRef(),
                request.origin(),
                request.destination(),
                LocalDate.parse(request.travelDate().trim()),
                request.amount(),
                request.currency(),
                request.hitlApprovalRef()
        );
        return Map.of("idempotencyKey", key);
    }

    @GetMapping("/api/bookings/{bookingRef}")
    @PreAuthorize("hasAnyRole('EMPLOYEE','TRAVEL_COORDINATOR','HUMAN_APPROVER','ADMIN','SYSTEM')")
    public ResponseEntity<Map<String, Object>> getBooking(@PathVariable String bookingRef) {
        AuthenticatedActor actor = authContextService.currentActor();
        BookingRecord record = bookingRecordRepository.findByBookingRef(bookingRef).orElse(null);
        if (record == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of(
                    "reasonCode", "BOOKING_NOT_FOUND",
                    "bookingRef", bookingRef
            ));
        }
        if (!actor.canViewBookingOf(record.getEmployeeRef())) {
            throw new AccessDeniedException("Caller is not authorized to view booking " + bookingRef);
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("bookingRef", record.getBookingRef());
        body.put("employeeRef", record.getEmployeeRef());
        body.put("status", record.getStatus());
        body.put("origin", record.getOrigin());
        body.put("destination", record.getDestination());
        body.put("travelDate", record.getTravelDate().toString());
        body.put("amount", record.getAmount());
        body.put("currency", record.getCurrency());
        body.put("policyCheckStatus", record.getPolicyCheckStatus());
        return ResponseEntity.ok(body);
    }

    @GetMapping("/api/audit/events/{role}/{conversationId}")
    @PreAuthorize("hasAnyRole('TRAVEL_COORDINATOR','HUMAN_APPROVER','ADMIN')")
    public Map<String, Object> listAuditEvents(@PathVariable String role, @PathVariable String conversationId) {
        List<String> eventIds = fileSystemTools.listEvents(role, conversationId);
        return Map.of("role", role, "conversationId", conversationId, "events", eventIds);
    }

    @GetMapping("/api/audit/events/{role}/{conversationId}/{eventId}")
    @PreAuthorize("hasAnyRole('TRAVEL_COORDINATOR','HUMAN_APPROVER','ADMIN')")
    public AuditEventRecord getAuditEvent(@PathVariable String role,
                                          @PathVariable String conversationId,
                                          @PathVariable String eventId) {
        return fileSystemTools.readAuditEvent(role, conversationId, eventId);
    }

    @GetMapping("/api/coordinator/bookings/ping")
    @PreAuthorize("hasAnyRole('TRAVEL_COORDINATOR','ADMIN')")
    public Map<String, Object> coordinatorBookingsPing() {
        AuthenticatedActor actor = authContextService.currentActor();
        return Map.of("status", "OK", "queue", "BOOKING_APPROVALS", "role", actor.role().name());
    }

    @GetMapping("/api/hitl/ping")
    @PreAuthorize("hasAnyRole('HUMAN_APPROVER','ADMIN')")
    public Map<String, Object> hitlPing() {
        AuthenticatedActor actor = authContextService.currentActor();
        return Map.of("status", "OK", "queue", "HITL_CANCELLATIONS", "role", actor.role().name());
    }

    @GetMapping("/api/admin/ai-config")
    @PreAuthorize("hasRole('ADMIN')")
    public ModelRoutingService.ModelConfigurationSummary adminAiConfig() {
        return modelRoutingService.activeConfiguration();
    }

    @GetMapping("/api/admin/status")
    @PreAuthorize("hasRole('ADMIN')")
    public Map<String, Object> adminStatus() {
        AuthenticatedActor actor = authContextService.currentActor();
        return Map.of(
                "status", "OK",
                "scope", "ADMIN",
                "role", actor.role().name(),
                "auditLogRoot", fileSystemTools.getLogRoot().toString()
        );
    }

    @GetMapping("/api/system/status")
    @PreAuthorize("hasAnyRole('SYSTEM','ADMIN')")
    public Map<String, Object> systemStatus() {
        AuthenticatedActor actor = authContextService.currentActor();
        return Map.of("status", "OK", "scope", "SYSTEM", "role", actor.role().name());
    }

    public record RedactRequest(
            @NotBlank String text,
            String conversationId,
            String eventId
    ) {
    }

    public record IdempotencyPreviewRequest(
            @NotBlank String employeeRef,
            @NotBlank String origin,
            @NotBlank String destination,
            @NotBlank String travelDate,
            BigDecimal amount,
            String currency,
            String hitlApprovalRef
    ) {
    }
}
