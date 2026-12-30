package com.traveldesk.api.persistence;

import com.traveldesk.api.pii.PiiRedactionService;
import com.traveldesk.api.security.AuthenticatedActor;
import com.traveldesk.api.security.Role;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class IdempotencyAndAppendOnlyTest {

    @Test
    void idempotencyKeyGenerator_isDeterministicAndNormalized() {
        IdempotencyKeyGenerator gen = new IdempotencyKeyGenerator();
        String k1 = gen.deriveBookingKey("emp-101", "Mysore", "Chennai",
                LocalDate.of(2026, 11, 10), new BigDecimal("6500"), "inr", "HITL-1");
        String k2 = gen.deriveBookingKey("EMP-101", "mysore ", " chennai",
                LocalDate.of(2026, 11, 10), new BigDecimal("6500.00"), "INR", "HITL-1");
        String k3 = gen.deriveBookingKey("EMP-101", "Mysore", "Chennai",
                LocalDate.of(2026, 11, 11), new BigDecimal("6500.00"), "INR", "HITL-1");

        assertThat(k1).isEqualTo(k2).startsWith("td-idem-");
        assertThat(k1).isNotEqualTo(k3);
        assertThat(gen.validateAndNormalize(k1)).isEqualTo(k1);

        assertThatThrownBy(() -> gen.validateAndNormalize("bad key with spaces"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> gen.validateAndNormalize("short"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> gen.deriveBookingKey("", "MYS", "MAA", LocalDate.now(), BigDecimal.ONE, "INR", null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void appendOnlyHistoryGuard_redactsRemarksBlocksMutationsAndRepoHasNoDeleteMethods() {
        AppendOnlyBookingHistoryRepository repo = mock(AppendOnlyBookingHistoryRepository.class);
        AppendOnlyHistoryGuard guard = new AppendOnlyHistoryGuard(repo, new PiiRedactionService());
        AuthenticatedActor actor = new AuthenticatedActor("u1", "EMP-101", Role.EMPLOYEE, "INDIA");

        when(repo.save(any(BookingHistoryRecord.class))).thenAnswer(inv -> inv.getArgument(0));
        when(repo.findByBookingRefOrderByCreatedAtAsc("TD-BK-1")).thenReturn(List.of());

        BookingHistoryRecord saved = guard.append(1L, "TD-BK-1", null, "CONFIRMED", actor,
                "BOOKING_CONFIRMED", "Contact user@example.com or 9898989898.");

        ArgumentCaptor<BookingHistoryRecord> captor = ArgumentCaptor.forClass(BookingHistoryRecord.class);
        verify(repo).save(captor.capture());
        assertThat(captor.getValue().getRemarks())
                .isEqualTo("Contact [REDACTED_EMAIL] or [REDACTED_PHONE].");
        assertThat(saved.getChangedRole()).isEqualTo("EMPLOYEE");
        assertThat(guard.listForBooking("TD-BK-1")).isEmpty();

        assertThatThrownBy(() -> guard.update(1L, "tamper"))
                .isInstanceOf(UnsupportedOperationException.class)
                .hasMessageContaining("append-only");
        assertThatThrownBy(() -> guard.delete(1L))
                .isInstanceOf(UnsupportedOperationException.class)
                .hasMessageContaining("append-only");

        boolean hasDeleteMethod = Arrays.stream(AppendOnlyBookingHistoryRepository.class.getMethods())
                .anyMatch(m -> m.getName().toLowerCase().contains("delete"));
        assertThat(hasDeleteMethod).isFalse();
    }
}
