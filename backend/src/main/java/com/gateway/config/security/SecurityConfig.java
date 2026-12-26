package com.gateway.config.security;

import com.gateway.merchant.application.MerchantAuthService;
import jakarta.servlet.DispatcherType;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.List;


@Configuration
public class SecurityConfig {

	private static final List<String> ALLOWED_METHODS = List.of("GET", "POST", "PUT", "DELETE", "PATCH");
	private static final String API_PATTERN = "/api/v1/**";
	private static final String THREE_DS_PATTERN = "/api/3ds/**";


	private final List<String> allowedOrigins;
	private final MerchantAuthService merchantAuthService;

	public SecurityConfig(
            @Value("${env.frontend.allowed-origins}") List<String> allowedOrigins,
            MerchantAuthService merchantAuthService) {

		this.allowedOrigins = List.copyOf(allowedOrigins);
		this.merchantAuthService = merchantAuthService;
    }


	@Bean
	@Order(1)
	public SecurityFilterChain merchantApi(HttpSecurity http) {

		ApiKeyAuthenticationFilter apiKeyAuthenticationFilter =
				new ApiKeyAuthenticationFilter(merchantAuthService);

		return http
				.cors(cors -> cors.configurationSource(corsConfigurationSource()))
				.securityMatcher(API_PATTERN)
				.authorizeHttpRequests(requests -> requests.anyRequest().authenticated())
				.sessionManagement(session ->
						session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
				.csrf(AbstractHttpConfigurer::disable)
				.exceptionHandling(errors ->
						errors.authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)))
				.addFilterBefore(apiKeyAuthenticationFilter, UsernamePasswordAuthenticationFilter.class)
				.build();
	}


	/**
	 * The shopper's browser during a 3D Secure challenge. It has no API key: the random token in the path is
	 * the only thing that names the challenge, so every request is
	 * let through and the service decides. No CSRF token: the issuer's page posts here from another site by
	 * design, and there is no session or cookie to steal. No CORS: only top-level navigations come here.
	 */
	@Bean
	@Order(2)
	public SecurityFilterChain threeDSecureBrowser(HttpSecurity http) {
		return http
				.securityMatcher(THREE_DS_PATTERN)
				.authorizeHttpRequests(requests -> requests.anyRequest().permitAll())
				.sessionManagement(session ->
						session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
				.csrf(AbstractHttpConfigurer::disable)
				.build();
	}


	@Bean
	@Order(3)
	public SecurityFilterChain everythingElse(HttpSecurity http) throws Exception {
		return http
				.authorizeHttpRequests(requests -> requests
						// The container's error page (/error), after an exception or a sendError()
						// anywhere, the /api/v1 chain included. Denied, every server error reached the
						// client as an empty 403. A direct request to /error is still denied: it is a
						// REQUEST dispatch, not an ERROR one. Only a real server shows this: MockMvc
						// never makes the ERROR dispatch.
						.dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
						.requestMatchers("/actuator/health", "/actuator/health/**").permitAll()
						.anyRequest().denyAll())
				.sessionManagement(session ->
						session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
				.build();
	}

	@Bean
	public CorsConfigurationSource corsConfigurationSource(){
		CorsConfiguration configuration = new CorsConfiguration();
		configuration.setAllowedOrigins(allowedOrigins);
		configuration.setAllowedMethods(ALLOWED_METHODS);
		configuration.setAllowedHeaders(List.of("*")); //----> pending to decide, maybe add a filter of only allowed headers

		UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
		source.registerCorsConfiguration(API_PATTERN, configuration);

		return source;
	}

}
