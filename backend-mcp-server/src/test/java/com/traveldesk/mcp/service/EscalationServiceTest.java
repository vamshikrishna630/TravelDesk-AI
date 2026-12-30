package com.traveldesk.mcp.service;

import com.traveldesk.mcp.domain.BookingStatus;
import com.traveldesk.mcp.domain.BookingTransaction;
import com.traveldesk.mcp.domain.EscalationCase;
import com.traveldesk.mcp.domain.EscalationPriority;
import com.traveldesk.mcp.dto.McpToolModels.EscalationRequest;
import com.traveldesk.mcp.dto.McpToolModels.EscalationResponse;
import com.traveldesk.mcp.repository.BookingTransactionRepository;
import com.traveldesk.mcp.repository.EscalationCaseRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class EscalationServiceTest {

    @Mock
    private EscalationCaseRepository escalationRepository;

    @Mock
    private BookingTransactionRepository bookingRepository;

    @Mock
    private BookingService bookingService;

    private EscalationService escalationService;

    @BeforeEach
    void setUp() {
        escalationService = new EscalationService(escalationRepository, bookingRepository, bookingService);
    }

    @Test
    void createEscalation_linksBookingAppendsHistoryAndScrubsResidualPii() {
        BookingTransaction booking = new BookingTransaction();
        booking.setBookingId(7L);
        booking.setBookingRef("TD-BK-ESC01");
        booking.setEmployeeRef("EMP-202");
        booking.setStatus(BookingStatus.REJECTED);

        when(bookingRepository.findByBookingRef("TD-BK-ESC01")).thenReturn(Optional.of(booking));
        when(escalationRepository.save(any(EscalationCase.class))).thenAnswer(inv -> {
            EscalationCase ec = inv.getArgument(0);
            ec.setCreatedAt(Instant.now());
            return ec;
        });

        EscalationResponse response = escalationService.createEscalation(new EscalationRequest(
                "TD-BK-ESC01",
                null,
                "Disagree with booking rejection",
                "HIGH",
                "Contact john.doe@example.com or 9898989898 regarding rejection.",
                "EMPLOYEE"
        ));

        assertThat(response.escalationRef()).startsWith("TD-ESC-");
        assertThat(response.bookingRef()).isEqualTo("TD-BK-ESC01");
        assertThat(response.status()).isEqualTo("OPEN");
        assertThat(response.priority()).isEqualTo("HIGH");
        assertThat(response.assignedQueue()).isEqualTo("DISPUTES_QUEUE");
        assertThat(booking.getStatus()).isEqualTo(BookingStatus.ESCALATED);

        ArgumentCaptor<EscalationCase> captor = ArgumentCaptor.forClass(EscalationCase.class);
        verify(escalationRepository).save(captor.capture());
        assertThat(captor.getValue().getRedactedDetails())
                .isEqualTo("Contact [REDACTED_EMAIL] or [REDACTED_PHONE] regarding rejection.")
                .doesNotContain("john.doe@example.com")
                .doesNotContain("9898989898");

        verify(bookingService).appendHistory(
                eq(booking),
                eq(BookingStatus.REJECTED),
                eq(BookingStatus.ESCALATED),
                eq("EMP-202"),
                eq("EMPLOYEE"),
                eq("ESCALATION_OPENED"),
                any()
        );
    }

    @Test
    void resolveQueue_routesCorrectlyByPriorityAndReason() {
        assertThat(escalationService.resolveQueue("Any issue", EscalationPriority.CRITICAL))
                .isEqualTo("URGENT_OPERATIONS");
        assertThat(escalationService.resolveQueue("Policy exception request", EscalationPriority.MEDIUM))
                .isEqualTo("POLICY_EXCEPTIONS");
        assertThat(escalationService.resolveQueue("I disagree with rejection", EscalationPriority.LOW))
                .isEqualTo("DISPUTES_QUEUE");
        assertThat(escalationService.resolveQueue("Need help with receipt", EscalationPriority.LOW))
                .isEqualTo("GENERAL_SUPPORT");
    }

    @Test
    void createEscalation_withoutBookingAndValidation() {
        when(escalationRepository.save(any(EscalationCase.class))).thenAnswer(inv -> {
            EscalationCase ec = inv.getArgument(0);
            ec.setCreatedAt(Instant.now());
            return ec;
        });

        EscalationResponse res = escalationService.createEscalation(new EscalationRequest(
                null, "EMP-1", "General issue", "INVALID_PRIO", "Details", null
        ));
        assertThat(res.priority()).isEqualTo("MEDIUM");
        assertThat(res.assignedQueue()).isEqualTo("GENERAL_SUPPORT");

        assertThatThrownBy(() -> escalationService.createEscalation(new EscalationRequest(
                null, "EMP-1", "", "LOW", "details", null)))
                .hasMessageContaining("reason");
        assertThatThrownBy(() -> escalationService.createEscalation(new EscalationRequest(
                null, "EMP-1", "reason", "LOW", " ", null)))
                .hasMessageContaining("redactedDetails");
    }
}
