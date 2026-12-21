package com.gateway;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import com.gateway.acquirer.FakeAcquirer;

/**
 * Real services for tests, the same versions as docker-compose-dev.yaml.
 * {@code @ServiceConnection} hands each container's host and port to Spring Boot,
 * so no URL or password is written anywhere.
 */
@TestConfiguration(proxyBeanMethods = false)
public class TestcontainersConfiguration {

	@Bean
	@ServiceConnection
	PostgreSQLContainer postgresContainer() {
		return new PostgreSQLContainer(DockerImageName.parse("postgres:18.7"));
	}

	// Redis has no dedicated Testcontainers class here: a GenericContainer named "redis" is enough
	// for Spring Boot. Without it, the Redis health check is DOWN and /actuator/health returns 503.
	@Bean
	@ServiceConnection(name = "redis")
	GenericContainer<?> redisContainer() {
		return new GenericContainer<>(DockerImageName.parse("redis:7")).withExposedPorts(6379);
	}

	// The application context needs a bank, and tests must never call a real one
	@Bean
	FakeAcquirer fakeAcquirer() {
		return new FakeAcquirer();
	}

	@Bean
	TestRepository testRepository(JdbcClient jdbcClient) {
		return new TestRepository(jdbcClient);
	}

}
