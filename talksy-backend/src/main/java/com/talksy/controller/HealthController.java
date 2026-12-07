package com.talksy.controller;

import com.talksy.dto.HealthResponse;
import com.talksy.service.DatabaseHealthService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;

@RestController
@RequestMapping("/api")
public class HealthController {

    private final DatabaseHealthService databaseHealthService;

    public HealthController(DatabaseHealthService databaseHealthService) {
        this.databaseHealthService = databaseHealthService;
    }

    @GetMapping("/health")
    public ResponseEntity<HealthResponse> getHealth() {
        boolean dbHealthy = databaseHealthService.isDatabaseHealthy();

        HealthResponse response = new HealthResponse();
        response.setTimestamp(Instant.now().toString());

        if (dbHealthy) {
            response.setStatus("UP");
            response.setDatabase("UP");
            return ResponseEntity.ok(response);
        } else {
            response.setStatus("DOWN");
            response.setDatabase("DOWN");
            response.setError("Database connectivity verification failed");
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(response);
        }
    }
}
