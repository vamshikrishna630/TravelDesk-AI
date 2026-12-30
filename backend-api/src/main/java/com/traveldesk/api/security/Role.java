package com.traveldesk.api.security;

import java.util.Locale;

/**
 * Authorized TravelDesk AI v2.0 enterprise roles.
 */
public enum Role {
    EMPLOYEE("Employee"),
    TRAVEL_COORDINATOR("Travel Coordinator"),
    ADMIN("Admin"),
    HUMAN_APPROVER("Human Approver"),
    SYSTEM("System");

    private final String displayName;

    Role(String displayName) {
        this.displayName = displayName;
    }

    public String displayName() {
        return displayName;
    }

    public String authority() {
        return "ROLE_" + name();
    }

    /**
     * Safe single-segment folder name used by FileSystemTools under the audit root.
     */
    public String logFolderName() {
        return name();
    }

    public static Role parseStrict(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("Role is required");
        }
        String normalized = raw.trim()
                .toUpperCase(Locale.ROOT)
                .replace(' ', '_')
                .replace('-', '_');
        if (normalized.startsWith("ROLE_")) {
            normalized = normalized.substring(5);
        }
        return Role.valueOf(normalized);
    }
}
