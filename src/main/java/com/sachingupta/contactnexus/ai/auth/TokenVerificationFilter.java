package com.sachingupta.contactnexus.ai.auth;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.UrlPathHelper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * Every request needs a Bearer token that ContactNexus-Service accepts, except
 * actuator and the error page. The verified user is stored as
 * {@link VerifiedUser#ATTRIBUTE} for controllers.
 *
 * <ul>
 *   <li>no Bearer token: 401 {@code missing_token}</li>
 *   <li>token rejected by the Service: 401 {@code invalid_token}</li>
 *   <li>Service unreachable or failing: 503 {@code auth_unavailable}, so the UI
 *       retries instead of signing the user out</li>
 * </ul>
 * Tokens are never logged.
 */
@Slf4j
@Component
public class TokenVerificationFilter extends OncePerRequestFilter {

    private static final String BEARER = "Bearer ";

    private final TokenVerifier verifier;

    public TokenVerificationFilter(TokenVerifier verifier) {
        this.verifier = verifier;
    }

    /**
     * Deny by default: only actuator and the error page are open. Matching an
     * allow-list (not "/api/") on the decoded path without ;params means encoded
     * or unusual paths that Spring MVC still routes to a controller can't skip the check.
     */
    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = UrlPathHelper.defaultInstance.getPathWithinApplication(request);
        return path.equals("/error") || path.equals("/actuator") || path.startsWith("/actuator/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String token = bearerToken(request.getHeader(HttpHeaders.AUTHORIZATION));
        if (token == null) {
            reject(response, HttpServletResponse.SC_UNAUTHORIZED, "missing_token");
            return;
        }
        VerifiedUser user;
        try {
            user = verifier.verify(token);
        } catch (InvalidTokenException e) {
            reject(response, HttpServletResponse.SC_UNAUTHORIZED, "invalid_token");
            return;
        } catch (AuthUnavailableException e) {
            log.warn("Could not verify a token: {}", e.getMessage());
            reject(response, HttpServletResponse.SC_SERVICE_UNAVAILABLE, "auth_unavailable");
            return;
        }
        request.setAttribute(VerifiedUser.ATTRIBUTE, user);
        chain.doFilter(request, response);
    }

    /** The token after "Bearer " (scheme case-insensitive), or null if absent or blank. */
    private static String bearerToken(String header) {
        if (header == null || !header.regionMatches(true, 0, BEARER, 0, BEARER.length())) {
            return null;
        }
        String token = header.substring(BEARER.length()).strip();
        return token.isEmpty() ? null : token;
    }

    private static void reject(HttpServletResponse response, int status, String error) throws IOException {
        response.setStatus(status);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write("{\"error\":\"" + error + "\"}");
    }
}
