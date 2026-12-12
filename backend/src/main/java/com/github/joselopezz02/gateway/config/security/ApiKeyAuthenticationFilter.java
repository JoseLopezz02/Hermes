package com.github.joselopezz02.gateway.config.security;

import com.github.joselopezz02.gateway.merchant.MerchantAuthService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.jspecify.annotations.NonNull;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;


public class ApiKeyAuthenticationFilter extends OncePerRequestFilter {

    private final MerchantAuthService merchantAuthService;

    public ApiKeyAuthenticationFilter(MerchantAuthService merchantAuthService) {
        this.merchantAuthService = merchantAuthService;
    }

    /**
     * Get key from header and set it into the filter chain, if the key is malformed or null
     * the SecurityConfig code will handle it returning a 401
     */
    @Override
    protected void doFilterInternal(@NonNull HttpServletRequest request,
                                    @NonNull HttpServletResponse response,
                                    @NonNull FilterChain filterChain) throws ServletException, IOException {

        String apiKey = merchantAuthService.getKeyFromHeader(request.getHeader(HttpHeaders.AUTHORIZATION));
        if (apiKey != null) {
            merchantAuthService.findActiveMerchantId(apiKey)
                    .ifPresent(merchantId -> authenticate(new AuthenticatedMerchant(merchantId)));
        }

        filterChain.doFilter(request, response);
    }

    private static void authenticate(AuthenticatedMerchant merchant) {

        var authentication = UsernamePasswordAuthenticationToken.authenticated(merchant, null, List.of());

        // A new context instead of getContext().setAuthentication(..): the Spring Security
        // reference recommends it to avoid race conditions across threads.
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context);
    }
}
