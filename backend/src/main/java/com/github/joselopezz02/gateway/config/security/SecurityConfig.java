package com.github.joselopezz02.gateway.config.security;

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
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.List;


@Configuration(proxyBeanMethods = false)
public class SecurityConfig {

	@Value("${env.frontend.allowed-origins}")
	private String allowedOrigins;

	private static final List<String> ALLOWED_METHODS = List.of("GET", "POST", "PUT", "DELETE", "PATCH");
	private static final String API_PATTERN = "/api/**";

	/**
	 * Merchant API. Stateless: every request proves who it is, no session cookie.
	 * CSRF is off because there is no cookie for a browser to send by itself.
	 * Until the API key filter exists, every /v1 request gets 401.
	 */
	@Bean
	@Order(1)
	SecurityFilterChain merchantApi(HttpSecurity http) throws Exception {
		return http
				.securityMatcher("/v1/**")
				.authorizeHttpRequests(requests -> requests.anyRequest().authenticated())
				.sessionManagement(session ->
						session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
				.csrf(AbstractHttpConfigurer::disable)
				.exceptionHandling(errors ->
						errors.authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)))
				.build();
	}


	@Bean
	@Order(2)
	SecurityFilterChain everythingElse(HttpSecurity http) throws Exception {
		return http
				.authorizeHttpRequests(requests -> requests
						.requestMatchers("/actuator/health", "/actuator/health/**").permitAll()
						.anyRequest().denyAll())
				.sessionManagement(session ->
						session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
				.build();
	}

	@Bean
	public CorsConfigurationSource corsConfigurationSource(){
		CorsConfiguration configuration = new CorsConfiguration();
		configuration.setAllowedOrigins(getAllowedOrigins());
		configuration.setAllowedMethods(ALLOWED_METHODS);
		//configuration.setAllowedHeaders()----> pending to decide

		UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
		source.registerCorsConfiguration(API_PATTERN, configuration);

		return source;
	}

	private  List<String> getAllowedOrigins() {
		return List.of(allowedOrigins.split(","));
	}

}
