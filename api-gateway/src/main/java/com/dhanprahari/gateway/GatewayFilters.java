package com.dhanprahari.gateway;

import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.cloud.gateway.filter.ratelimit.KeyResolver;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.core.context.ReactiveSecurityContextHolder;
import org.springframework.security.core.context.SecurityContext;
import reactor.core.publisher.Mono;

@Configuration(proxyBeanMethods = false)
public class GatewayFilters {

    /**
     * Audit integrity: downstream services trust {@code X-Actor} for "who changed this rule / approved this draft".
     * The client's own header is discarded and replaced with the authenticated JWT subject, so it cannot be spoofed.
     */
    @Bean
    GlobalFilter actorHeaderFilter() {
        return (exchange, chain) -> ReactiveSecurityContextHolder.getContext()
                .map(SecurityContext::getAuthentication)
                .map(auth -> exchange.mutate().request(r -> r.headers(h -> {
                    h.remove("X-Actor");
                    h.add("X-Actor", auth.getName());
                })).build())
                .defaultIfEmpty(exchange.mutate().request(r -> r.headers(h -> h.remove("X-Actor"))).build())
                .flatMap(chain::filter);
    }

    /** Rate-limit bucket per authenticated user (falls back to client IP). */
    @Bean
    KeyResolver userKeyResolver() {
        return exchange -> ReactiveSecurityContextHolder.getContext()
                .map(ctx -> ctx.getAuthentication().getName())
                .switchIfEmpty(Mono.fromSupplier(() -> exchange.getRequest().getRemoteAddress() == null ? "unknown"
                        : exchange.getRequest().getRemoteAddress().getAddress().getHostAddress()));
    }
}
