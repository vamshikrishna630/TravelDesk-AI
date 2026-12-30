package com.traveldesk.api.persistence;

import org.springframework.data.repository.Repository;

import java.util.List;
import java.util.Optional;

/**
 * Append-only Spring Data Repository: deliberately does NOT extend JpaRepository/CrudRepository
 * so delete/deleteById/deleteAll are never exposed.
 */
public interface AppendOnlyBookingHistoryRepository extends Repository<BookingHistoryRecord, Long> {

    BookingHistoryRecord save(BookingHistoryRecord entry);

    List<BookingHistoryRecord> findByBookingRefOrderByCreatedAtAsc(String bookingRef);

    Optional<BookingHistoryRecord> findById(Long historyId);
}
