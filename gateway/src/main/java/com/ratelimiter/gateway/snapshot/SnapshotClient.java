package com.ratelimiter.gateway.snapshot;

import java.io.IOException;
import java.io.InputStream;
import java.net.http.HttpClient;
import java.net.http.HttpClient.Version;
import java.time.Duration;

import org.springframework.http.HttpHeaders;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/**
 * One short-timeout client for {@code GET /internal/v1/snapshot}. It is not the demo-service client.
 */
public final class SnapshotClient implements AutoCloseable {

    static final String INTERNAL_TOKEN_HEADER = "X-Internal-Token";

    private final HttpClient httpClient;
    private final RestClient restClient;
    private final String internalToken;

    public SnapshotClient(String baseUrl, Duration connectTimeout, Duration readTimeout, String internalToken) {
        this.internalToken = internalToken;
        this.httpClient = HttpClient.newBuilder()
                .version(Version.HTTP_1_1)
                .connectTimeout(connectTimeout)
                .build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(httpClient);
        factory.setReadTimeout(readTimeout);
        this.restClient = RestClient.builder().baseUrl(stripTrailingSlash(baseUrl)).requestFactory(factory).build();
    }

    public SnapshotFetch get(String etag) {
        return restClient.get()
                .uri("/internal/v1/snapshot")
                .headers(headers -> {
                    if (etag != null && !etag.isBlank()) {
                        headers.set(HttpHeaders.IF_NONE_MATCH, etag);
                    }
                    headers.set(INTERNAL_TOKEN_HEADER, internalToken);
                })
                .exchange((request, response) -> {
                    byte[] body = read(response.getBody());
                    return new SnapshotFetch(response.getStatusCode().value(), body, response.getHeaders().getETag());
                });
    }

    @Override
    public void close() {
        httpClient.close();
    }

    private static byte[] read(InputStream body) throws IOException {
        if (body == null) {
            return new byte[0];
        }
        try (InputStream in = body) {
            return in.readAllBytes();
        }
    }

    private static String stripTrailingSlash(String baseUrl) {
        if (baseUrl.endsWith("/")) {
            return baseUrl.substring(0, baseUrl.length() - 1);
        }
        return baseUrl;
    }

    public record SnapshotFetch(int status, byte[] body, String etag) {
    }
}
