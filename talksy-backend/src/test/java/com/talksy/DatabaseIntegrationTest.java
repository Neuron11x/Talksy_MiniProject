package com.talksy;

import com.talksy.service.DatabaseHealthService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Live MySQL Integration Test.
 *
 * This test only executes when the DB_PASSWORD environment variable has been explicitly
 * supplied by the developer for their local MySQL instance. When executed, it starts the
 * full Spring Boot context, executes Flyway migrations, validates Hibernate schema mappings,
 * and verifies that the database connection is live.
 *
 * If DB_PASSWORD is not set, this test is safely skipped so that ordinary builds and CI
 * pipelines do not fail due to missing local machine credentials.
 */
@SpringBootTest
@EnabledIfEnvironmentVariable(named = "DB_PASSWORD", matches = ".+")
class DatabaseIntegrationTest {

    @Autowired(required = false)
    private DatabaseHealthService databaseHealthService;

    @Test
    void verifyLiveMySQLConnectionAndSchema() {
        org.junit.jupiter.api.Assertions.assertNotNull(databaseHealthService,
                "DatabaseHealthService must be loaded in the application context");
        assertTrue(databaseHealthService.isDatabaseHealthy(),
                "Expected live database connection to report healthy status");
    }
}
