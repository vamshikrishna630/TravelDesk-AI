package com.traveldesk.mcp.repository;

import com.traveldesk.mcp.domain.EscalationCase;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface EscalationCaseRepository extends JpaRepository<EscalationCase, Long> {

    Optional<EscalationCase> findByEscalationRef(String escalationRef);

    List<EscalationCase> findByBookingRefOrderByCreatedAtDesc(String bookingRef);
}
