package com.talksy.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestTemplate;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Health check and connectivity verification endpoint for Groq LLM integration.
 * Publicly accessible under /api/health/** as permitted by SecurityConfig.
 */
@RestController
@RequestMapping("/api/health/groq")
public class GroqHealthController {

    private static final Logger log = LoggerFactory.getLogger(GroqHealthController.class);
    private static final String GROQ_API_URL = "https://api.groq.com/openai/v1/chat/completions";

    @Value("${groq.api.key:}")
    private String groqApiKey;

    @Value("${groq.model:openai/gpt-oss-20b}")
    private String groqModel;

    private final ObjectMapper objectMapper;
    private final RestTemplate restTemplate;

    public GroqHealthController(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(8_000);
        factory.setReadTimeout(15_000);
        this.restTemplate = new RestTemplate(factory);
    }

    @GetMapping
    public ResponseEntity<Map<String, Object>> checkGroqConnectivity() {
        Map<String, Object> resp = new LinkedHashMap<>();

        if (groqApiKey == null || groqApiKey.isBlank()) {
            resp.put("status", "DOWN");
            resp.put("error", "GROQ_API_KEY is not configured");
            resp.put("model", groqModel);
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(resp);
        }

        long start = System.currentTimeMillis();
        try {
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_JSON);
            headers.setBearerAuth(groqApiKey);

            Map<String, Object> body = new LinkedHashMap<>();
            body.put("model", groqModel);
            body.put("messages", List.of(Map.of("role", "user", "content", "ping")));
            body.put("max_tokens", 5);

            HttpEntity<Map<String, Object>> request = new HttpEntity<>(body, headers);
            ResponseEntity<String> apiRes = restTemplate.postForEntity(GROQ_API_URL, request, String.class);
            long latency = System.currentTimeMillis() - start;

            if (apiRes.getStatusCode().is2xxSuccessful() && apiRes.getBody() != null) {
                JsonNode root = objectMapper.readTree(apiRes.getBody());
                String returnedModel = root.path("model").asText(groqModel);
                JsonNode usageNode = root.path("usage");

                resp.put("status", "UP");
                resp.put("provider", "Groq");
                resp.put("configuredModel", groqModel);
                resp.put("responseModel", returnedModel);
                resp.put("latencyMs", latency);
                resp.put("httpStatus", apiRes.getStatusCode().value());
                if (!usageNode.isMissingNode()) {
                    resp.put("tokenUsage", objectMapper.convertValue(usageNode, Map.class));
                }

                log.info("Groq health check succeeded in {} ms (model: {})", latency, returnedModel);
                return ResponseEntity.ok(resp);
            } else {
                resp.put("status", "DOWN");
                resp.put("httpStatus", apiRes.getStatusCode().value());
                resp.put("latencyMs", latency);
                return ResponseEntity.status(HttpStatus.BAD_GATEWAY).body(resp);
            }
        } catch (Exception e) {
            long latency = System.currentTimeMillis() - start;
            resp.put("status", "DOWN");
            resp.put("error", e.getMessage());
            resp.put("configuredModel", groqModel);
            resp.put("latencyMs", latency);
            log.warn("Groq health check failed in {} ms: {}", latency, e.getMessage());
            return ResponseEntity.status(HttpStatus.BAD_GATEWAY).body(resp);
        }
    }
}

