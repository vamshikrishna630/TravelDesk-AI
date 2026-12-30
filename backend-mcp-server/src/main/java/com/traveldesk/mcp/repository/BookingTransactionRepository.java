package com.traveldesk.mcp.repository;

import com.traveldesk.mcp.domain.BookingTransaction;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface BookingTransactionRepository extends JpaRepository<BookingTransaction, Long> {

    Optional<BookingTransaction> findByBookingRef(String bookingRef);

    Optional<BookingTransaction> findByIdempotencyKey(String idempotencyKey);
}
