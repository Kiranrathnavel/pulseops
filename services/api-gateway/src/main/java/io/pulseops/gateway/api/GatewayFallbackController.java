package io.pulseops.gateway.api;

import io.pulseops.common.api.ApiErrorResponse;
import org.springframework.cloud.gateway.support.ServerWebExchangeUtils;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.net.URI;
import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.Map;

/**
 * Provides degraded-mode JSON 503 responses when Spring Cloud Gateway circuit breakers open or time out.
 */
@RestController
public class GatewayFallbackController {

    public static ApiErrorResponse buildError(HttpStatus status, String code, String message, String path) {
        return new ApiErrorResponse(
                Instant.now(),
                status.value(),
                status.getReasonPhrase(),
                code,
                message,
                path,
                Map.of()
        );
    }

    @RequestMapping({"/fallback/{service}", "/fallback"})
    public Mono<ResponseEntity<ApiErrorResponse>> fallback(
            @PathVariable(required = false) String service,
            ServerWebExchange exchange) {
        String originalPath = resolveOriginalPath(exchange);
        String target = (service == null || service.isBlank()) ? "downstream" : service;
        ApiErrorResponse body = buildError(
                HttpStatus.SERVICE_UNAVAILABLE,
                "SERVICE_UNAVAILABLE",
                "Downstream service '" + target + "' is temporarily unavailable. Please retry shortly.",
                originalPath
        );
        return Mono.just(ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .header("X-PulseOps-Fallback", "true")
                .body(body));
    }

    private String resolveOriginalPath(ServerWebExchange exchange) {
        LinkedHashSet<URI> originalUris = exchange.getAttribute(ServerWebExchangeUtils.GATEWAY_ORIGINAL_REQUEST_URL_ATTR);
        if (originalUris != null && !originalUris.isEmpty()) {
            URI first = originalUris.iterator().next();
            if (first.getPath() != null && !first.getPath().isBlank()) {
                return first.getPath();
            }
        }
        return exchange.getRequest().getPath().value();
    }
}
