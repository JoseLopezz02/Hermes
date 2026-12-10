package com.github.joselopezz02.gateway.config;

import java.time.Clock;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * The one clock the application reads time from. Services get it by constructor
 * injection and pass the current {@code Instant} into the domain, so a test can
 * use {@code Clock.fixed(...)} to check things like "expires after 7 days".
 */
@Configuration(proxyBeanMethods = false)
public class ClockConfig {

	@Bean
	Clock clock() {
		return Clock.systemUTC();
	}

}
