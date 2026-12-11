package com.github.joselopezz02.gateway;

import org.springframework.boot.SpringApplication;

public class TestPaymentGatewayApplication {

	public static void main(String[] args) {
		SpringApplication.from(PaymentGatewayApplication::main)
				.with(TestcontainersConfiguration.class)
				.withAdditionalProfiles("dev")
				.run(args);
	}

}
