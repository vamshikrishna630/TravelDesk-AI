package com.traveldesk.mcp.repository;

import com.traveldesk.mcp.domain.BookingStatusHistory;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface BookingStatusHistoryRepository extends JpaRepository<BookingStatusHistory, Long> {

    List<BookingStatusHistory> findByBookingRefOrderByCreatedAtAsc(String bookingRef);

    long countByBookingRef(String bookingRef);
}
