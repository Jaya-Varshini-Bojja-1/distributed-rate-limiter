package com.ratelimiter.config.security;

import java.io.IOException;

import com.ratelimiter.config.error.ErrorCodes;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.http.HttpStatus;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Created inside the security filter chain. This class is not a Spring bean.
 */
public final class InternalTokenFilter extends OncePerRequestFilter {

    public static final String HEADER = "X-Internal-Token";

    private static final String DETAIL = "Authentication is required.";

    private final String expected;

    public InternalTokenFilter(String expected) {
        this.expected = expected;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {
        String path = request.getRequestURI();
        if (path == null || !path.startsWith("/internal/")) {
            filterChain.doFilter(request, response);
            return;
        }
        if (!InternalTokens.matches(expected, request.getHeader(HEADER))) {
            SecurityProblems.write(request, response, HttpStatus.UNAUTHORIZED, ErrorCodes.UNAUTHORIZED, DETAIL);
            return;
        }
        filterChain.doFilter(request, response);
    }
}
