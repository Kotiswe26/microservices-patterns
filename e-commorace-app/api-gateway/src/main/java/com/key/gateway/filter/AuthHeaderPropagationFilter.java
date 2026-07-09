package com.key.gateway.filter;

import lombok.extern.slf4j.Slf4j;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.security.core.context.ReactiveSecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.util.List;

/**
 * Propagates JWT claims as simple HTTP headers to downstream services.
 *
 * After the gateway validates the JWT, this filter adds:
 *   X-User-Id    → the JWT "sub" claim (user's numeric ID as string)
 *   X-User-Roles → comma-separated roles, e.g. "ROLE_CUSTOMER"
 *
 * Downstream services can read these headers instead of parsing the JWT themselves.
 * Note: downstream services MUST also validate the JWT — do not trust headers alone,
 * because a client could forge headers if they bypass the gateway.
 */
@Slf4j
@Component
public class AuthHeaderPropagationFilter implements GlobalFilter, Ordered {

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        return ReactiveSecurityContextHolder.getContext()
                .flatMap(ctx -> {
                    var auth = ctx.getAuthentication();
                    if (auth instanceof JwtAuthenticationToken jwtAuth) {
                        Jwt jwt = jwtAuth.getToken();
                        String userId = jwt.getSubject();
                        List<String> roles = jwt.getClaimAsStringList("roles");
                        String rolesHeader = roles != null ? String.join(",", roles) : "";

                        ServerWebExchange mutated = exchange.mutate()
                                .request(r -> {
                                    r.headers(h -> {
                                        h.remove("X-User-Id");
                                        h.remove("X-User-Roles");
                                    });
                                    r.header("X-User-Id", userId);
                                    r.header("X-User-Roles", rolesHeader);
                                })
                                .build();
                        return chain.filter(mutated);
                    }
                    return chain.filter(exchange);
                })
                .switchIfEmpty(chain.filter(exchange));  // unauthenticated requests pass through (public paths)
    }

    @Override
    public int getOrder() {
        return -90;  // Run after security filter (negative = high priority) but before routing
    }
}
