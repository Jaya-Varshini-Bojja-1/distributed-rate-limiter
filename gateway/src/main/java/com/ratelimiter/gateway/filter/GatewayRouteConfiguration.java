package com.ratelimiter.gateway.filter;

import static org.springframework.cloud.gateway.server.mvc.filter.BeforeFilterFunctions.uri;
import static org.springframework.cloud.gateway.server.mvc.handler.GatewayRouterFunctions.route;
import static org.springframework.cloud.gateway.server.mvc.handler.HandlerFunctions.http;
import static org.springframework.web.servlet.function.RequestPredicates.path;

import com.ratelimiter.gateway.config.GatewayProperties;
import com.ratelimiter.gateway.error.GatewayProblems;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.function.RouterFunction;
import org.springframework.web.servlet.function.ServerResponse;

@Configuration
public class GatewayRouteConfiguration {

    @Bean
    RouterFunction<ServerResponse> gatewayRoute(
            GatewayProperties properties,
            GatewayRequestFilter requestFilter,
            GatewayProblems problems) {
        RouterFunction<ServerResponse> api = route("demo-service")
                .route(path("/api/**"), http())
                .before(uri(origin(properties.demoBaseUrl())))
                .filter(requestFilter)
                .build();
        // Actuator health stays on this process. The catch-all must not turn it into a 404.
        RouterFunction<ServerResponse> unmatched = route("unmatched")
                .route(path("/**").and(path("/actuator/**").negate()), problems::notFound)
                .build();
        return api.and(unmatched);
    }

    private static String origin(String baseUrl) {
        if (baseUrl.endsWith("/")) {
            return baseUrl.substring(0, baseUrl.length() - 1);
        }
        return baseUrl;
    }
}
