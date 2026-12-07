package com.talksy.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.List;

@Component
public class TranscriptionWorkerClient {

    private static final Logger log = LoggerFactory.getLogger(TranscriptionWorkerClient.class);
    private static final String SECRET_HEADER = "X-Internal-Secret";

    private final RestClient restClient;
    private final String secretToken;

    public record WorkerHealth(
            String status,
            String device,
            String computeType,
            String model,
            String gpuName,
            Long freeVramMb,
            Boolean diarizationEnabled,
            String diarizationModel
    ) {}

    public record TranscribeRequest(
            String media_path,
            String language,
            Boolean vad_filter,
            String model_name,
            Boolean enable_diarization
    ) {}

    public record WorkerSegment(
            Integer sequence_order,
            String speaker_label,
            String speaker_label_source,
            Double speaker_confidence,
            String start_time,
            String end_time,
            String content
    ) {
        public WorkerSegment(Integer sequence_order, String speaker_label, String start_time, String end_time, String content) {
            this(sequence_order, speaker_label, null, null, start_time, end_time, content);
        }
    }

    public record TranscriptionResult(
            String status,
            String model_name,
            String processing_device,
            String compute_type,
            String detected_language,
            Double language_probability,
            Double duration_seconds,
            List<WorkerSegment> segments,
            String raw_text,
            String diarization_status,
            Integer speaker_count,
            String diarization_device,
            String diarization_error_message,
            String error_code,
            String error_message
    ) {
        public TranscriptionResult(
                String status,
                String model_name,
                String processing_device,
                String compute_type,
                String detected_language,
                Double language_probability,
                Double duration_seconds,
                List<WorkerSegment> segments,
                String raw_text,
                String error_code,
                String error_message
        ) {
            this(status, model_name, processing_device, compute_type, detected_language,
                    language_probability, duration_seconds, segments, raw_text,
                    "NOT_REQUESTED", 0, null, null, error_code, error_message);
        }
    }

    public record WorkerSpeakerTurn(
            String speaker_label,
            Double start_time,
            Double end_time
    ) {}

    public record DiarizeRequest(
            String media_path,
            String model_name
    ) {}

    public record DiarizationResult(
            String status,
            String model_name,
            String device,
            Integer speaker_count,
            List<WorkerSpeakerTurn> speakers,
            String error_code,
            String error_message
    ) {}

    public TranscriptionWorkerClient(
            @Value("${talksy.transcriber.url:http://127.0.0.1:8085}") String transcriberUrl,
            @Value("${talksy.transcriber.token:talksy-internal-transcription-secret}") String secretToken
    ) {
        this.secretToken = secretToken;
        // Use SimpleClientHttpRequestFactory (HTTP/1.1) instead of the default
        // JdkClientHttpRequestFactory which sends HTTP/2 upgrade headers that
        // uvicorn rejects with "Invalid HTTP request received" (400).
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(10_000);  // 10 s connect
        requestFactory.setReadTimeout(300_000);    // 5 min read — transcription can be slow
        this.restClient = RestClient.builder()
                .requestFactory(requestFactory)
                .baseUrl(transcriberUrl)
                .defaultHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                .defaultHeader(SECRET_HEADER, secretToken)
                .build();
        log.info("Initialized TranscriptionWorkerClient (HTTP/1.1) with baseUrl: {}", transcriberUrl);
    }

    public WorkerHealth checkHealth() {
        try {
            return restClient.get()
                    .uri("/internal/health")
                    .accept(org.springframework.http.MediaType.APPLICATION_JSON)
                    .retrieve()
                    .body(WorkerHealth.class);
        } catch (Exception e) {
            log.warn("Transcription worker health check failed: {}", e.getMessage());
            return new WorkerHealth("DOWN", "unknown", "unknown", "none", null, null, false, null);
        }
    }

    public TranscriptionResult transcribe(String mediaPath, String language, String modelName) {
        TranscribeRequest request = new TranscribeRequest(
                mediaPath,
                language,
                true,
                modelName != null ? modelName : "small",
                true
        );

        try {
            TranscriptionResult result = restClient.post()
                    .uri("/internal/transcribe")
                    .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                    .body(request)
                    .retrieve()
                    .body(TranscriptionResult.class);

            if (result == null) {
                return new TranscriptionResult(
                        "FAILED",
                        modelName,
                        null,
                        null,
                        null,
                        null,
                        null,
                        List.of(),
                        "",
                        "FAILED",
                        0,
                        null,
                        null,
                        "EMPTY_RESPONSE",
                        "Transcription worker returned an empty response"
                );
            }
            return result;
        } catch (Exception e) {
            log.error("Transcription worker call failed for media path {}: {}", mediaPath, e.getMessage());
            return new TranscriptionResult(
                    "FAILED",
                    modelName,
                    null,
                    null,
                    null,
                    null,
                    null,
                    List.of(),
                    "",
                    "FAILED",
                    0,
                    null,
                    null,
                    "WORKER_ERROR",
                    "Transcription worker communication error: " + e.getMessage()
            );
        }
    }

    public DiarizationResult diarize(String mediaPath, String modelName) {
        DiarizeRequest request = new DiarizeRequest(mediaPath, modelName);
        try {
            DiarizationResult result = restClient.post()
                    .uri("/internal/diarize")
                    .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                    .body(request)
                    .retrieve()
                    .body(DiarizationResult.class);

            if (result == null) {
                return new DiarizationResult(
                        "FAILED",
                        modelName != null ? modelName : "pyannote/speaker-diarization-community-1",
                        null,
                        0,
                        List.of(),
                        "EMPTY_RESPONSE",
                        "Diarization worker returned an empty response"
                );
            }
            return result;
        } catch (Exception e) {
            log.error("Diarization worker call failed for media path {}: {}", mediaPath, e.getMessage());
            return new DiarizationResult(
                    "FAILED",
                    modelName != null ? modelName : "pyannote/speaker-diarization-community-1",
                    null,
                    0,
                    List.of(),
                    "WORKER_ERROR",
                    "Diarization worker communication error: " + e.getMessage()
            );
        }
    }
}
