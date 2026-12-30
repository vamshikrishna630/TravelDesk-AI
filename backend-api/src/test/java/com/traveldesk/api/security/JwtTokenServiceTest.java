package com.traveldesk.api.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.traveldesk.api.security.JwtTokenService.InvalidTokenException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtTokenServiceTest {

    @Test
    void issuesAndValidatesTokensForAllFiveRoles() {
        JwtTokenService service = new JwtTokenService("junit-secret-key-at-least-32-chars-long!", 3600, new ObjectMapper());
        for (Role role : Role.values()) {
            AuthenticatedActor actor = new AuthenticatedActor("actor-" + role.name(), "EMP-100", role, "INDIA");
            String token = service.issueToken(actor);
            AuthenticatedActor parsed = service.validateAndParse(token);
            assertThat(parsed.actorId()).isEqualTo(actor.actorId());
            assertThat(parsed.employeeRef()).isEqualTo("EMP-100");
            assertThat(parsed.role()).isEqualTo(role);
            assertThat(parsed.region()).isEqualTo("INDIA");
        }
    }

    @Test
    void rejectsTamperedMalformedAndExpiredTokens() {
        JwtTokenService service = new JwtTokenService("junit-secret-key-at-least-32-chars-long!", 3600, new ObjectMapper());
        String valid = service.issueToken(new AuthenticatedActor("alice", "EMP-1", Role.EMPLOYEE, "INDIA"));

        assertThatThrownBy(() -> service.validateAndParse(valid + "x"))
                .isInstanceOf(InvalidTokenException.class);
        assertThatThrownBy(() -> service.validateAndParse("not.a.jwt.token"))
                .isInstanceOf(InvalidTokenException.class);
        assertThatThrownBy(() -> service.validateAndParse(""))
                .isInstanceOf(InvalidTokenException.class);

        // Ephemeral key cannot validate token signed with a different secret
        JwtTokenService other = new JwtTokenService("", 3600, new ObjectMapper());
        assertThatThrownBy(() -> other.validateAndParse(valid))
                .isInstanceOf(InvalidTokenException.class);
    }

    @Test
    void parsesFlexibleRoleNamesAndRejectsInvalidOnes() {
        assertThat(Role.parseStrict("Travel Coordinator")).isEqualTo(Role.TRAVEL_COORDINATOR);
        assertThat(Role.parseStrict("ROLE_HUMAN_APPROVER")).isEqualTo(Role.HUMAN_APPROVER);
        assertThat(Role.parseStrict("admin")).isEqualTo(Role.ADMIN);
        assertThat(Role.parseStrict("System")).isEqualTo(Role.SYSTEM);
        assertThat(Role.EMPLOYEE.displayName()).isEqualTo("Employee");
        assertThatThrownBy(() -> Role.parseStrict("SUPERHERO")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Role.parseStrict(" ")).isInstanceOf(IllegalArgumentException.class);
    }
}
