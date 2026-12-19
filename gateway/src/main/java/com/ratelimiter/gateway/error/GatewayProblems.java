package com.ratelimiter.gateway.error;

import java.net.URI;

import com.ratelimiter.core.ConsumeResult;
import com.ratelimiter.gateway.http.RateLimitHeaders;
import com.ratelimiter.gateway.web.GatewayHeaders;
import com.ratelimiter.gateway.web.RequestIds;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.function.ServerRequest;
import org.springframework.web.servlet.function.ServerResponse;

@Component
public class GatewayProblems {

    public ServerResponse notFound(ServerRequest request) {
        return problem(HttpStatus.NOT_FOUND, ErrorCodes.NOT_FOUND, "No route matches this path.", request);
    }

    public ServerResponse unauthorized(ServerRequest request) {
        return problem(
                HttpStatus.UNAUTHORIZED,
                ErrorCodes.UNAUTHORIZED,
                "A valid API key is required.",
                request);
    }

    public ServerResponse forbidden(ServerRequest request) {
        return problem(
                HttpStatus.FORBIDDEN,
                ErrorCodes.CLIENT_SUSPENDED,
                "This client is suspended.",
                request);
    }

    public ServerResponse unavailable(ServerRequest request) {
        return problem(
                HttpStatus.SERVICE_UNAVAILABLE,
                ErrorCodes.SERVICE_UNAVAILABLE,
                "Configuration is not available.",
                request,
                1L,
                null);
    }

    public ServerResponse tooManyRequests(ServerRequest request, ConsumeResult result) {
        long retryAfter = RateLimitHeaders.retryAfterSeconds(result.retryAfterMs());
        return problem(
                HttpStatus.TOO_MANY_REQUESTS,
                ErrorCodes.RATE_LIMIT_EXCEEDED,
                "Rate limit exceeded. Retry after " + retryAfter + " second(s).",
                request,
                result);
    }

    public ServerResponse badGateway(ServerRequest request, ConsumeResult allowed) {
        return problem(
                HttpStatus.BAD_GATEWAY,
                ErrorCodes.BAD_GATEWAY,
                "The backend could not be reached.",
                request,
                allowed);
    }

    public ServerResponse gatewayTimeout(ServerRequest request, ConsumeResult allowed) {
        return problem(
                HttpStatus.GATEWAY_TIMEOUT,
                ErrorCodes.GATEWAY_TIMEOUT,
                "The backend timed out.",
                request,
                allowed);
    }

    public ServerResponse internal(ServerRequest request) {
        return problem(
                HttpStatus.INTERNAL_SERVER_ERROR,
                ErrorCodes.INTERNAL_ERROR,
                "An unexpected error occurred.",
                request);
    }

    private static ServerResponse problem(HttpStatus status, String code, String detail, ServerRequest request) {
        return problem(status, code, detail, request, null, null);
    }

    private static ServerResponse problem(
            HttpStatus status,
            String code,
            String detail,
            ServerRequest request,
            ConsumeResult rateLimit) {
        return problem(status, code, detail, request, null, rateLimit);
    }

    private static ServerResponse problem(
            HttpStatus status,
            String code,
            String detail,
            ServerRequest request,
            Long retryAfterSeconds,
            ConsumeResult rateLimit) {
        String requestId = RequestIds.current();
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setTitle(status.getReasonPhrase());
        problem.setType(URI.create("about:blank"));
        problem.setInstance(URI.create(request.path()));
        problem.setProperty("code", code);
        problem.setProperty("requestId", requestId);
        ServerResponse.BodyBuilder builder = ServerResponse.status(status)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .header(GatewayHeaders.REQUEST_ID, requestId);
        if (status == HttpStatus.UNAUTHORIZED) {
            builder.header(GatewayHeaders.AUTHENTICATE, GatewayHeaders.API_KEY_SCHEME);
        }
        if (retryAfterSeconds != null) {
            builder.header(GatewayHeaders.RETRY_AFTER, Long.toString(retryAfterSeconds));
        }
        if (rateLimit != null) {
            HttpHeaders rateLimitHeaders = new HttpHeaders();
            RateLimitHeaders.apply(rateLimitHeaders, rateLimit);
            rateLimitHeaders.forEach((name, values) -> builder.header(name, values.toArray(String[]::new)));
        }
        return builder.body(problem);
    }
}
