package com.traveldesk.api.controller;

import com.traveldesk.api.security.AuthenticatedActor;
import com.traveldesk.api.security.JwtTokenService;
import com.traveldesk.api.security.Role;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * Local development / demo JWT issuer gated by traveldesk.security.dev-auth-enabled=true.
 * Disabled in production where an enterprise OIDC/IdP issues tokens.
 */
@RestController
@RequestMapping("/api/auth")
@ConditionalOnProperty(name = "traveldesk.security.dev-auth-enabled", havingValue = "true")
public class DevAuthController {

    private final JwtTokenService jwtTokenService;

    public DevAuthController(JwtTokenService jwtTokenService) {
        this.jwtTokenService = jwtTokenService;
    }

    @PostMapping("/dev-token")
    public Map<String, Object> issueDevToken(@Valid @RequestBody DevTokenRequest request) {
        Role role = Role.parseStrict(request.role());
        String empRef = (request.employeeRef() != null && !request.employeeRef().isBlank())
                ? request.employeeRef().trim()
                : request.actorId().trim();
        String region = (request.region() != null && !request.region().isBlank())
                ? request.region().trim()
                : "INDIA";
        AuthenticatedActor actor = new AuthenticatedActor(request.actorId().trim(), empRef, role, region);
        String token = jwtTokenService.issueToken(actor);
        return Map.of(
                "token", token,
                "tokenType", "Bearer",
                "actorId", actor.actorId(),
                "employeeRef", actor.employeeRef(),
                "role", actor.role().name(),
                "region", actor.region()
        );
    }

    public record DevTokenRequest(
            @NotBlank String actorId,
            String employeeRef,
            @NotBlank String role,
            String region
    ) {
    }
}
