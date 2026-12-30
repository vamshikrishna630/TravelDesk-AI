package com.traveldesk.api.security;

import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.Arrays;
import java.util.List;

/**
 * Fail-closed RBAC Spring Security configuration covering all 5 TravelDesk roles.
 */
@Configuration
@EnableWebSecurity
@EnableMethodSecurity
public class SecurityConfig {

    private final JwtAuthenticationFilter jwtAuthenticationFilter;
    private final boolean devAuthEnabled;
    private final List<String> allowedOrigins;

    public SecurityConfig(
            JwtAuthenticationFilter jwtAuthenticationFilter,
            @Value("${traveldesk.security.dev-auth-enabled:false}") boolean devAuthEnabled,
            @Value("${traveldesk.security.cors-allowed-origins:http://localhost:4200}") String originsCsv
    ) {
        this.jwtAuthenticationFilter = jwtAuthenticationFilter;
        this.devAuthEnabled = devAuthEnabled;
        this.allowedOrigins = Arrays.stream(originsCsv.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toList();
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
                .csrf(AbstractHttpConfigurer::disable)
                .cors(cors -> cors.configurationSource(corsConfigurationSource()))
                .sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .exceptionHandling(ex -> ex
                        .authenticationEntryPoint((req, res, e) -> {
                            res.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
                            res.setContentType(MediaType.APPLICATION_JSON_VALUE);
                            res.getWriter().write("{\"error\":\"UNAUTHORIZED\",\"reasonCode\":\"AUTH_REQUIRED\",\"message\":\"Valid Bearer token required.\"}");
                        })
                        .accessDeniedHandler((req, res, e) -> {
                            res.setStatus(HttpServletResponse.SC_FORBIDDEN);
                            res.setContentType(MediaType.APPLICATION_JSON_VALUE);
                            res.getWriter().write("{\"error\":\"FORBIDDEN\",\"reasonCode\":\"RBAC_DENIED\",\"message\":\"Insufficient role permissions for this resource.\"}");
                        })
                )
                .authorizeHttpRequests(auth -> {
                    auth.requestMatchers("/actuator/health", "/actuator/info").permitAll();
                    auth.requestMatchers("/swagger-ui.html", "/swagger-ui/**", "/v3/api-docs/**").permitAll();
                    if (devAuthEnabled) {
                        auth.requestMatchers(HttpMethod.POST, "/api/auth/dev-token").permitAll();
                    }
                    auth.requestMatchers("/ai/traveldesk/**").hasAnyRole(
                            "EMPLOYEE", "TRAVEL_COORDINATOR", "HUMAN_APPROVER", "ADMIN", "SYSTEM");
                    auth.requestMatchers("/api/bookings/**").hasAnyRole(
                            "EMPLOYEE", "TRAVEL_COORDINATOR", "HUMAN_APPROVER", "ADMIN", "SYSTEM");
                    auth.requestMatchers(HttpMethod.GET, "/kb/documents/**").hasAnyRole(
                            "EMPLOYEE", "TRAVEL_COORDINATOR", "HUMAN_APPROVER", "ADMIN", "SYSTEM");
                    auth.requestMatchers(HttpMethod.POST, "/kb/documents/**").hasAnyRole(
                            "TRAVEL_COORDINATOR", "ADMIN", "SYSTEM");
                    auth.requestMatchers("/api/coordinator/**").hasAnyRole(
                            "TRAVEL_COORDINATOR", "ADMIN");
                    auth.requestMatchers("/api/hitl/**").hasAnyRole(
                            "HUMAN_APPROVER", "ADMIN");
                    auth.requestMatchers("/api/audit/**").hasAnyRole(
                            "TRAVEL_COORDINATOR", "HUMAN_APPROVER", "ADMIN");
                    auth.requestMatchers("/api/system/**").hasAnyRole("SYSTEM", "ADMIN");
                    auth.requestMatchers("/api/admin/**").hasRole("ADMIN");
                    // Fail-closed: any unmatched endpoint is explicitly denied.
                    auth.anyRequest().denyAll();
                })
                .addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class);

        return http.build();
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration config = new CorsConfiguration();
        config.setAllowedOrigins(allowedOrigins);
        config.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        config.setAllowedHeaders(List.of("Authorization", "Content-Type", "X-Request-Id", "X-Idempotency-Key"));
        config.setExposedHeaders(List.of("X-Request-Id", "X-Trace-Id"));
        config.setAllowCredentials(true);
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", config);
        return source;
    }
}
