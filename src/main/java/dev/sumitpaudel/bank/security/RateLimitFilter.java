package dev.sumitpaudel.bank.security;

import java.io.IOException;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.filter.OncePerRequestFilter;

import dev.sumitpaudel.bank.config.BankProperties;
import dev.sumitpaudel.bank.config.BankProperties.Policy;

/**
 * Applies the strictest matching policy to each API request. Auth endpoints are keyed by
 * client IP to slow credential stuffing; everything else is keyed by user when a valid
 * token is present, so one customer cannot exhaust another's allowance.
 */
class RateLimitFilter extends OncePerRequestFilter {

    private final RateLimiter limiter;
    private final BankProperties.RateLimit policies;

    RateLimitFilter(RateLimiter limiter, BankProperties.RateLimit policies) {
        this.limiter = limiter;
        this.policies = policies;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith("/api/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String path = request.getRequestURI();
        String caller = callerKey(request);

        String policyName;
        Policy policy;
        if (path.startsWith("/api/auth/")) {
            policyName = "auth";
            policy = policies.auth();
            caller = "ip:" + request.getRemoteAddr();
        } else if (path.equals("/api/transfers") && "POST".equals(request.getMethod())) {
            policyName = "transfers";
            policy = policies.transfers();
        } else {
            policyName = "general";
            policy = policies.general();
        }

        RateLimiter.Decision decision = limiter.tryAcquire(policyName + "|" + caller, policy);
        if (!decision.allowed()) {
            response.setHeader(HttpHeaders.RETRY_AFTER, Long.toString(decision.retryAfterSeconds()));
            ProblemResponses.write(response, HttpStatus.TOO_MANY_REQUESTS, "rate_limited",
                    "Too many requests. Try again later.");
            return;
        }
        chain.doFilter(request, response);
    }

    private static String callerKey(HttpServletRequest request) {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication instanceof JwtAuthenticationToken jwtAuth) {
            return "user:" + jwtAuth.getToken().getSubject();
        }
        return "ip:" + request.getRemoteAddr();
    }
}
