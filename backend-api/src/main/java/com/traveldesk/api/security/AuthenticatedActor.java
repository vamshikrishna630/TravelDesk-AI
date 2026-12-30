package com.traveldesk.api.security;

import java.security.Principal;

public record AuthenticatedActor(
        String actorId,
        String employeeRef,
        Role role,
        String region
) implements Principal {

    @Override
    public String getName() {
        return actorId;
    }

    public boolean isPrivileged() {
        return role == Role.TRAVEL_COORDINATOR
                || role == Role.HUMAN_APPROVER
                || role == Role.ADMIN
                || role == Role.SYSTEM;
    }

    public boolean canViewBookingOf(String ownerEmployeeRef) {
        if (ownerEmployeeRef == null || ownerEmployeeRef.isBlank()) {
            return false;
        }
        return isPrivileged() || ownerEmployeeRef.equalsIgnoreCase(employeeRef);
    }
}
