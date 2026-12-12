package com.github.joselopezz02.gateway.config.security;

import com.github.joselopezz02.gateway.merchant.MerchantAuthService;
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


	@Bean
	@Order(2)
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
