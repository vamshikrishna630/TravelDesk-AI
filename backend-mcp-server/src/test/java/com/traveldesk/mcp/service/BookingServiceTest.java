package com.traveldesk.mcp.service;

import com.traveldesk.mcp.domain.BookingStatus;
import com.traveldesk.mcp.domain.BookingStatusHistory;
import com.traveldesk.mcp.domain.BookingTransaction;
import com.traveldesk.mcp.domain.PolicyCheckStatus;
import com.traveldesk.mcp.dto.McpToolModels.BookingStatusRequest;
import com.traveldesk.mcp.dto.McpToolModels.BookingStatusResponse;
import com.traveldesk.mcp.dto.McpToolModels.BookingTransactionRequest;
import com.traveldesk.mcp.dto.McpToolModels.BookingTransactionResponse;
import com.traveldesk.mcp.repository.BookingStatusHistoryRepository;
import com.traveldesk.mcp.repository.BookingTransactionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class BookingServiceTest {

    @Mock
    private BookingTransactionRepository bookingRepository;

    @Mock
    private BookingStatusHistoryRepository historyRepository;

    private BookingService bookingService;

    @BeforeEach
    void setUp() {
        bookingService = new BookingService(bookingRepository, historyRepository);
    }

    @Test
    void createBooking_persistsNewBookingAndAppendOnlyHistory() {
        BookingTransactionRequest request = new BookingTransactionRequest(
                "EMP-101",
                "Mysore to Chennai economy flight",
                "Mysore",
                "Chennai",
                LocalDate.of(2026, 11, 10),
                LocalDate.of(2026, 11, 12),
                new BigDecimal("6500.00"),
                "inr",
                null,
                "idem-mys-maa-001",
                "EMPLOYEE",
                "HITL-101",
                "COMPLIANT"
        );

        when(bookingRepository.findByIdempotencyKey("idem-mys-maa-001")).thenReturn(Optional.empty());
        when(bookingRepository.saveAndFlush(any(BookingTransaction.class))).thenAnswer(inv -> {
            BookingTransaction tx = inv.getArgument(0);
            tx.setBookingId(1L);
            tx.setCreatedAt(Instant.now());
            tx.setUpdatedAt(Instant.now());
            return tx;
        });

        BookingTransactionResponse response = bookingService.createBooking(request);

        assertThat(response.bookingRef()).startsWith("TD-BK-");
        assertThat(response.status()).isEqualTo("CONFIRMED");
        assertThat(response.idempotentReplay()).isFalse();
        assertThat(response.currency()).isEqualTo("INR");
        assertThat(response.confirmation()).startsWith("CONF-");
        assertThat(response.policyCheckStatus()).isEqualTo("COMPLIANT");

        ArgumentCaptor<BookingStatusHistory> historyCaptor = ArgumentCaptor.forClass(BookingStatusHistory.class);
        verify(historyRepository).save(historyCaptor.capture());
        assertThat(historyCaptor.getValue().getPreviousStatus()).isNull();
        assertThat(historyCaptor.getValue().getNewStatus()).isEqualTo(BookingStatus.CONFIRMED);
        assertThat(historyCaptor.getValue().getReasonCode()).isEqualTo("BOOKING_CONFIRMED");
    }

    @Test
    void createBooking_withDuplicateIdempotencyKey_returnsOriginalWithoutDuplicate() {
        BookingTransaction existing = sampleBooking("TD-BK-ORIG01", "EMP-101", "idem-dup-001");
        when(bookingRepository.findByIdempotencyKey("idem-dup-001")).thenReturn(Optional.of(existing));

        BookingTransactionResponse response = bookingService.createBooking(new BookingTransactionRequest(
                "EMP-101", "Duplicate try", "Mysore", "Chennai",
                LocalDate.of(2026, 11, 10), null, new BigDecimal("6500.00"),
                "INR", "CONF-ORIG", "idem-dup-001", "EMPLOYEE", "HITL-1", "COMPLIANT"
        ));

        assertThat(response.bookingRef()).isEqualTo("TD-BK-ORIG01");
        assertThat(response.idempotentReplay()).isTrue();
        verify(bookingRepository, never()).saveAndFlush(any());
        verify(historyRepository, never()).save(any());
    }

    @Test
    void createBooking_handlesConcurrentIntegrityViolationAsIdempotentReplay() {
        BookingTransaction existing = sampleBooking("TD-BK-RACE01", "EMP-101", "idem-race-001");
        when(bookingRepository.findByIdempotencyKey("idem-race-001"))
                .thenReturn(Optional.empty())
                .thenReturn(Optional.of(existing));
        when(bookingRepository.saveAndFlush(any(BookingTransaction.class)))
                .thenThrow(new DataIntegrityViolationException("duplicate key"));

        BookingTransactionResponse response = bookingService.createBooking(new BookingTransactionRequest(
                "EMP-101", "Race flight", "Mysore", "Chennai",
                LocalDate.of(2026, 11, 10), null, new BigDecimal("6500.00"),
                "INR", "CONF-RACE", "idem-race-001", "EMPLOYEE", "HITL-2", "UNKNOWN_POLICY"
        ));

        assertThat(response.bookingRef()).isEqualTo("TD-BK-RACE01");
        assertThat(response.idempotentReplay()).isTrue();
    }

    @Test
    void createBooking_validatesRequiredFields() {
        assertThatThrownBy(() -> bookingService.createBooking(null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> bookingService.createBooking(new BookingTransactionRequest(
                " ", "Trip", "BLR", "DEL", LocalDate.of(2026, 11, 10), null,
                BigDecimal.TEN, "INR", null, "k1", null, null, null)))
                .hasMessageContaining("employeeRef");
        assertThatThrownBy(() -> bookingService.createBooking(new BookingTransactionRequest(
                "EMP-1", " ", "BLR", "DEL", LocalDate.of(2026, 11, 10), null,
                BigDecimal.TEN, "INR", null, "k1", null, null, null)))
                .hasMessageContaining("itinerarySummary");
        assertThatThrownBy(() -> bookingService.createBooking(new BookingTransactionRequest(
                "EMP-1", "Trip", "", "DEL", LocalDate.of(2026, 11, 10), null,
                BigDecimal.TEN, "INR", null, "k1", null, null, null)))
                .hasMessageContaining("origin and destination");
        assertThatThrownBy(() -> bookingService.createBooking(new BookingTransactionRequest(
                "EMP-1", "Trip", "BLR", "DEL", null, null,
                BigDecimal.TEN, "INR", null, "k1", null, null, null)))
                .hasMessageContaining("travelDate");
        assertThatThrownBy(() -> bookingService.createBooking(new BookingTransactionRequest(
                "EMP-1", "Trip", "BLR", "DEL", LocalDate.of(2026, 11, 10), LocalDate.of(2026, 11, 9),
                BigDecimal.TEN, "INR", null, "k1", null, null, null)))
                .hasMessageContaining("returnDate");
        assertThatThrownBy(() -> bookingService.createBooking(new BookingTransactionRequest(
                "EMP-1", "Trip", "BLR", "DEL", LocalDate.of(2026, 11, 10), null,
                new BigDecimal("-1"), "INR", null, "k1", null, null, null)))
                .hasMessageContaining("amount");
        assertThatThrownBy(() -> bookingService.createBooking(new BookingTransactionRequest(
                "EMP-1", "Trip", "BLR", "DEL", LocalDate.of(2026, 11, 10), null,
                BigDecimal.TEN, "INR", null, " ", null, null, null)))
                .hasMessageContaining("idempotencyKey");
        when(bookingRepository.findByIdempotencyKey("k-bad-cur")).thenReturn(Optional.empty());
        assertThatThrownBy(() -> bookingService.createBooking(new BookingTransactionRequest(
                "EMP-1", "Trip", "BLR", "DEL", LocalDate.of(2026, 11, 10), null,
                BigDecimal.TEN, "IN", null, "k-bad-cur", null, null, null)))
                .hasMessageContaining("3-letter ISO");
    }

    @Test
    void getBookingStatus_enforcesOwnershipAndPrivilegedRoles() {
        BookingTransaction booking = sampleBooking("TD-BK-OWN01", "EMP-101", "idem-own");
        when(bookingRepository.findByBookingRef("TD-BK-OWN01")).thenReturn(Optional.of(booking));
        when(historyRepository.countByBookingRef("TD-BK-OWN01")).thenReturn(2L);

        BookingStatusResponse ownerRes = bookingService.getBookingStatus(
                new BookingStatusRequest("TD-BK-OWN01", "EMP-101", "EMPLOYEE"));
        assertThat(ownerRes.authorized()).isTrue();
        assertThat(ownerRes.found()).isTrue();
        assertThat(ownerRes.status()).isEqualTo("CONFIRMED");
        assertThat(ownerRes.historyCount()).isEqualTo(2L);
        assertThat(ownerRes.permittedNextAction()).isEqualTo("REQUEST_CHANGE_OR_CANCEL_OR_ESCALATE");

        BookingStatusResponse otherEmployeeRes = bookingService.getBookingStatus(
                new BookingStatusRequest("TD-BK-OWN01", "EMP-999", "EMPLOYEE"));
        assertThat(otherEmployeeRes.authorized()).isFalse();
        assertThat(otherEmployeeRes.status()).isEqualTo("FORBIDDEN");
        assertThat(otherEmployeeRes.itinerarySummary()).isNull();
        assertThat(otherEmployeeRes.reasonCode()).isEqualTo("UNAUTHORIZED_ACCESS");

        BookingStatusResponse coordRes = bookingService.getBookingStatus(
                new BookingStatusRequest("TD-BK-OWN01", "COORD-01", "TRAVEL_COORDINATOR"));
        assertThat(coordRes.authorized()).isTrue();
        assertThat(coordRes.status()).isEqualTo("CONFIRMED");
    }

    @Test
    void getBookingStatus_handlesMissingAndBlankInputs() {
        when(bookingRepository.findByBookingRef("TD-BK-MISS")).thenReturn(Optional.empty());
        BookingStatusResponse missing = bookingService.getBookingStatus(
                new BookingStatusRequest("TD-BK-MISS", "EMP-1", "EMPLOYEE"));
        assertThat(missing.found()).isFalse();
        assertThat(missing.reasonCode()).isEqualTo("BOOKING_NOT_FOUND");

        assertThatThrownBy(() -> bookingService.getBookingStatus(new BookingStatusRequest("", "EMP-1", "EMPLOYEE")))
                .hasMessageContaining("bookingRef");
        assertThatThrownBy(() -> bookingService.getBookingStatus(new BookingStatusRequest("TD-BK-1", "", "EMPLOYEE")))
                .hasMessageContaining("requesterRef");
    }

    @Test
    void bookingStatus_permittedNextActionsAreDefinedForAllStatuses() {
        for (BookingStatus status : BookingStatus.values()) {
            assertThat(status.permittedNextAction()).isNotBlank();
        }
    }

    private BookingTransaction sampleBooking(String ref, String empRef, String idemKey) {
        BookingTransaction tx = new BookingTransaction();
        tx.setBookingId(10L);
        tx.setBookingRef(ref);
        tx.setEmployeeRef(empRef);
        tx.setIdempotencyKey(idemKey);
        tx.setItinerarySummary("Mysore to Chennai flight");
        tx.setOrigin("Mysore");
        tx.setDestination("Chennai");
        tx.setTravelDate(LocalDate.of(2026, 11, 10));
        tx.setAmount(new BigDecimal("6500.00"));
        tx.setCurrency("INR");
        tx.setConfirmationRef("CONF-ORIG");
        tx.setStatus(BookingStatus.CONFIRMED);
        tx.setPolicyCheckStatus(PolicyCheckStatus.COMPLIANT);
        tx.setCreatedAt(Instant.now());
        tx.setUpdatedAt(Instant.now());
        return tx;
    }
}
