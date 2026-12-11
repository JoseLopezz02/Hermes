package com.github.joselopezz02.gateway.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.assertj.MockMvcTester;

import com.github.joselopezz02.gateway.TestcontainersConfiguration;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("dev")
@Import(TestcontainersConfiguration.class)
class SecurityConfigTest {

	private final MockMvcTester mvc;

	SecurityConfigTest(@Autowired MockMvcTester mvc) {
		this.mvc = mvc;
	}

	@Test
	void healthCheckIsPublic() {
		assertThat(mvc.get().uri("/actuator/health")).hasStatus(HttpStatus.OK);
	}

	@Test
	void merchantApiNeedsAuthentication() {
		assertThat(mvc.post().uri("/api/v1/payments")).hasStatus(HttpStatus.UNAUTHORIZED);
	}

	@Test
	void otherActuatorEndpointsAreRefused() {
		assertThat(mvc.get().uri("/actuator/env")).hasStatus(HttpStatus.FORBIDDEN);
	}

	@Test
	void unknownPathsAreRefused() {
		assertThat(mvc.get().uri("/admin")).hasStatus(HttpStatus.FORBIDDEN);
	}

}
