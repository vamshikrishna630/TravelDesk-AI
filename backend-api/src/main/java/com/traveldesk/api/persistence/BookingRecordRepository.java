package com.traveldesk.api.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface BookingRecordRepository extends JpaRepository<BookingRecord, Long> {

    Optional<BookingRecord> findByBookingRef(String bookingRef);

    Optional<BookingRecord> findByIdempotencyKey(String idempotencyKey);

    List<BookingRecord> findByEmployeeRefOrderByCreatedAtDesc(String employeeRef);
}
