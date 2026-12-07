package dev.sumitpaudel.bank.security;

import java.util.UUID;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter.ReferrerPolicy;

import com.nimbusds.jose.jwk.source.ImmutableSecret;

import dev.sumitpaudel.bank.audit.AuditAction;
import dev.sumitpaudel.bank.audit.AuditEntry;
import dev.sumitpaudel.bank.audit.AuditService;
import dev.sumitpaudel.bank.config.BankProperties;
import dev.sumitpaudel.bank.crypto.KeyMaterial;

@Configuration
public class SecurityConfig {

    @Bean
    SecurityFilterChain apiSecurity(HttpSecurity http, RateLimiter rateLimiter, BankProperties properties,
            AuthenticationEntryPoint entryPoint, AccessDeniedHandler accessDeniedHandler) throws Exception {
        http
                // Stateless bearer-token API: no cookies or sessions, so CSRF does not apply.
                .csrf(csrf -> csrf.disable())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.POST, "/api/auth/register", "/api/auth/login",
                                "/api/auth/refresh", "/api/auth/logout")
                        .permitAll()
                        .requestMatchers(HttpMethod.GET, "/actuator/health").permitAll()
                        .requestMatchers("/api/admin/**").hasRole("ADMIN")
                        .requestMatchers("/api/**").hasAnyRole("CUSTOMER", "ADMIN")
                        // Deny by default: anything not listed above is closed.
                        .anyRequest().denyAll())
                .oauth2ResourceServer(oauth -> oauth
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(jwtAuthenticationConverter()))
                        .authenticationEntryPoint(entryPoint)
                        .accessDeniedHandler(accessDeniedHandler))
                .exceptionHandling(errors -> errors
                        .authenticationEntryPoint(entryPoint)
                        .accessDeniedHandler(accessDeniedHandler))
                .headers(headers -> headers
                        .contentSecurityPolicy(csp -> csp.policyDirectives("default-src 'none'; frame-ancestors 'none'"))
                        .referrerPolicy(referrer -> referrer.policy(ReferrerPolicy.NO_REFERRER)))
                .addFilterAfter(new RateLimitFilter(rateLimiter, properties.rateLimit()),
                        BearerTokenAuthenticationFilter.class);
        return http.build();
    }

    @Bean
    RateLimiter rateLimiter() {
        return new RateLimiter();
    }

    @Bean
    AuthenticationEntryPoint problemAuthenticationEntryPoint() {
        return (request, response, ex) -> ProblemResponses.write(response, HttpStatus.UNAUTHORIZED,
                "unauthorized", "A valid access token is required.");
    }

    @Bean
    AccessDeniedHandler auditingAccessDeniedHandler(AuditService audit) {
        return (request, response, ex) -> {
            UUID actorId = null;
            String actorEmail = null;
            if (request.getUserPrincipal() instanceof JwtAuthenticationToken jwt) {
                actorId = UUID.fromString(jwt.getToken().getSubject());
                actorEmail = jwt.getToken().getClaimAsString("email");
            }
            audit.recordIndependently(AuditEntry.failure(actorId, actorEmail, AuditAction.ACCESS_DENIED, "endpoint",
                    request.getMethod() + " " + request.getRequestURI(), null));
            ProblemResponses.write(response, HttpStatus.FORBIDDEN, "forbidden",
                    "You do not have permission to perform this action.");
        };
    }

    @Bean
    JwtEncoder jwtEncoder(BankProperties properties) {
        return new NimbusJwtEncoder(new ImmutableSecret<>(jwtKey(properties)));
    }

    @Bean
    JwtDecoder jwtDecoder(BankProperties properties) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(jwtKey(properties))
                .macAlgorithm(MacAlgorithm.HS256)
                .build();
        // Checks signature, expiry (with a small clock-skew allowance) and our issuer.
        decoder.setJwtValidator(JwtValidators.createDefaultWithIssuer(properties.security().jwt().issuer()));
        return decoder;
    }

    private static JwtAuthenticationConverter jwtAuthenticationConverter() {
        JwtGrantedAuthoritiesConverter authorities = new JwtGrantedAuthoritiesConverter();
        authorities.setAuthoritiesClaimName("roles");
        authorities.setAuthorityPrefix("ROLE_");
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(authorities);
        return converter;
    }

    private static SecretKey jwtKey(BankProperties properties) {
        byte[] raw = KeyMaterial.decode(properties.security().jwt().secret(), "bank.security.jwt.secret", 32);
        return new SecretKeySpec(raw, "HmacSHA256");
    }
}
