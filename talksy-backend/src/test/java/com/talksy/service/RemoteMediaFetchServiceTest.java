package com.talksy.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import com.talksy.entity.MeetingMedia;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RemoteMediaFetchServiceTest {

    @TempDir
    Path tempStorageDir;

    private MediaStorageService storageService;
    private ObjectMapper objectMapper;

    @BeforeEach
    void setUp() {
        storageService = new MediaStorageService(tempStorageDir.toString(), 500);
        objectMapper = new ObjectMapper();
    }

    private RemoteMediaFetchService strictService(RemoteMediaFetchService.DnsResolver resolver) {
        return new RemoteMediaFetchService(storageService, objectMapper, resolver, false, false, 5000, 10000);
    }

    private RemoteMediaFetchService localTestService(long maxMb) {
        MediaStorageService smallStorage = new MediaStorageService(tempStorageDir.toString(), maxMb);
        return new RemoteMediaFetchService(smallStorage, objectMapper, InetAddress::getAllByName, true, true, 5000, 10000);
    }

    @Test
    @DisplayName("Should reject blank, invalid syntax, non-HTTPS, credentialed, and non-443 ports")
    void testBasicUrlValidation() {
        RemoteMediaFetchService service = strictService(host -> new InetAddress[]{InetAddress.getByAddress(new byte[]{93, (byte) 184, (byte) 216, 34})});

        assertThatThrownBy(() -> service.validateSourceUrl("   "))
                .isInstanceOf(RemoteMediaFetchService.RemoteFetchException.class)
                .hasMessageContaining("cannot be blank");

        assertThatThrownBy(() -> service.validateSourceUrl("not a url"))
                .isInstanceOf(RemoteMediaFetchService.RemoteFetchException.class);

        assertThatThrownBy(() -> service.validateSourceUrl("http://cdn.example.com/meeting.mp4"))
                .isInstanceOf(RemoteMediaFetchService.RemoteFetchException.class)
                .hasMessageContaining("Only HTTPS");

        assertThatThrownBy(() -> service.validateSourceUrl("file:///etc/passwd"))
                .isInstanceOf(RemoteMediaFetchService.RemoteFetchException.class)
                .hasMessageContaining("Unsupported URL scheme");

        assertThatThrownBy(() -> service.validateSourceUrl("https://user:secret@cdn.example.com/meeting.mp4"))
                .isInstanceOf(RemoteMediaFetchService.RemoteFetchException.class)
                .hasMessageContaining("credentials");

        assertThatThrownBy(() -> service.validateSourceUrl("https://cdn.example.com:3306/meeting.mp4"))
                .isInstanceOf(RemoteMediaFetchService.RemoteFetchException.class)
                .hasMessageContaining("Port 3306");
    }

    @Test
    @DisplayName("Should block localhost, private, loopback, CGNAT, and cloud metadata IPs")
    void testSsrfBlockedAddresses() {
        List<byte[]> blockedIpv4s = List.of(
                new byte[]{127, 0, 0, 1},
                new byte[]{10, 0, 0, 1},
                new byte[]{(byte) 172, 16, 0, 10},
                new byte[]{(byte) 192, (byte) 168, 1, 50},
                new byte[]{(byte) 169, (byte) 254, (byte) 169, (byte) 254},
                new byte[]{100, 64, 0, 1},
                new byte[]{0, 0, 0, 0},
                new byte[]{(byte) 198, 18, 0, 1}
        );

        for (byte[] ip : blockedIpv4s) {
            RemoteMediaFetchService service = strictService(host -> new InetAddress[]{InetAddress.getByAddress(host, ip)});
            assertThatThrownBy(() -> service.validateSourceUrl("https://media.example.com/call.mp4"))
                    .isInstanceOf(RemoteMediaFetchService.RemoteFetchException.class)
                    .hasMessageContaining("restricted private, loopback, or metadata");
        }

        RemoteMediaFetchService localhostService = strictService(host -> new InetAddress[]{InetAddress.getLoopbackAddress()});
        assertThatThrownBy(() -> localhostService.validateSourceUrl("https://localhost/call.mp4"))
                .isInstanceOf(RemoteMediaFetchService.RemoteFetchException.class)
                .hasMessageContaining("not permitted");

        RemoteMediaFetchService internalService = strictService(host -> new InetAddress[]{InetAddress.getByAddress(new byte[]{93, (byte) 184, (byte) 216, 34})});
        assertThatThrownBy(() -> internalService.validateSourceUrl("https://metadata.google.internal/computeMetadata/v1/"))
                .isInstanceOf(RemoteMediaFetchService.RemoteFetchException.class)
                .hasMessageContaining("not permitted");
    }

    @Test
    @DisplayName("Should block IPv6 loopback, link-local, unique-local, and IPv4-mapped private addresses")
    void testSsrfIpv6Blocking() throws UnknownHostException {
        assertThat(RemoteMediaFetchService.isBlockedNetworkAddress(InetAddress.getByName("::1"))).isTrue();
        assertThat(RemoteMediaFetchService.isBlockedNetworkAddress(InetAddress.getByName("fe80::1"))).isTrue();
        assertThat(RemoteMediaFetchService.isBlockedNetworkAddress(InetAddress.getByName("fc00::1"))).isTrue();
        assertThat(RemoteMediaFetchService.isBlockedNetworkAddress(InetAddress.getByName("fd12:3456:789a::1"))).isTrue();
        assertThat(RemoteMediaFetchService.isBlockedNetworkAddress(InetAddress.getByName("::ffff:127.0.0.1"))).isTrue();
        assertThat(RemoteMediaFetchService.isBlockedNetworkAddress(InetAddress.getByAddress("public", new byte[]{93, (byte) 184, (byte) 216, 34}))).isFalse();
    }

    @Test
    @DisplayName("Should cleanly reject unsupported auth-gated / HTML platform links without bypassing")
    void testUnsupportedPlatformDetection() {
        RemoteMediaFetchService service = strictService(host -> new InetAddress[]{InetAddress.getByAddress(new byte[]{93, (byte) 184, (byte) 216, 34})});

        assertThatThrownBy(() -> service.validateSourceUrl("https://www.youtube.com/watch?v=dQw4w9WgXcQ"))
                .isInstanceOf(RemoteMediaFetchService.RemoteFetchException.class)
                .hasMessageContaining("YouTube web URLs are not supported");

        assertThatThrownBy(() -> service.validateSourceUrl("https://youtu.be/dQw4w9WgXcQ"))
                .isInstanceOf(RemoteMediaFetchService.RemoteFetchException.class)
                .hasMessageContaining("YouTube");

        assertThatThrownBy(() -> service.validateSourceUrl("https://meet.google.com/abc-defg-hij"))
                .isInstanceOf(RemoteMediaFetchService.RemoteFetchException.class)
                .hasMessageContaining("Google Meet");

        assertThatThrownBy(() -> service.validateSourceUrl("https://drive.google.com/file/d/12345/view"))
                .isInstanceOf(RemoteMediaFetchService.RemoteFetchException.class)
                .hasMessageContaining("Google Drive");

        assertThatThrownBy(() -> service.validateSourceUrl("https://us02web.zoom.us/rec/share/abc123"))
                .isInstanceOf(RemoteMediaFetchService.RemoteFetchException.class)
                .hasMessageContaining("Zoom");
    }

    @Test
    @DisplayName("Should redact query parameters from signed URLs for safe logging and DTO output")
    void testRedactsQueryParameters() {
        RemoteMediaFetchService service = strictService(host -> new InetAddress[]{InetAddress.getByAddress(new byte[]{93, (byte) 184, (byte) 216, 34})});
        RemoteMediaFetchService.ValidatedSourceUrl validated = service.validateSourceUrl(
                "https://cdn.example.com/recordings/standup.mp4?X-Amz-Signature=topsecret&Expires=999999#frag"
        );

        assertThat(validated.provider()).isEqualTo(RemoteMediaFetchService.SourceProvider.DIRECT_HTTPS);
        assertThat(validated.redactedUrl()).isEqualTo("https://cdn.example.com/recordings/standup.mp4?[REDACTED]");
        assertThat(validated.normalizedUrl()).doesNotContain("#frag");
        assertThat(validated.suggestedFilename()).isEqualTo("standup.mp4");
        assertThat(validated.suggestedMediaType()).isEqualTo(MeetingMedia.MediaType.VIDEO);
    }

    @Test
    @DisplayName("Should fetch and verify real MP4, WebM, MP3, and VTT streams while rejecting HTML and oversized payloads")
    void testHttpFetchFormatsAndValidation() throws Exception {
        byte[] fakeMp4 = new byte[]{0, 0, 0, 24, 'f', 't', 'y', 'p', 'i', 's', 'o', 'm', 0, 0, 0, 1};
        byte[] fakeWebm = new byte[]{0x1A, 0x45, (byte) 0xDF, (byte) 0xA3, 0x01, 0x00, 0x00, 0x00};
        byte[] fakeMp3 = new byte[]{'I', 'D', '3', 3, 0, 0, 0, 0, 0, 0};
        byte[] vttBytes = "WEBVTT\n\n00:00:01.000 --> 00:00:04.000\nAlice: Let's ship the release.\n".getBytes(StandardCharsets.UTF_8);
        byte[] htmlPage = "<!DOCTYPE html><html><body>Login required</body></html>".getBytes(StandardCharsets.UTF_8);

        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        try {
            server.createContext("/video.mp4", exchange -> {
                exchange.getResponseHeaders().add("Content-Type", "video/mp4");
                exchange.sendResponseHeaders(200, fakeMp4.length);
                try (OutputStream os = exchange.getResponseBody()) {
                    os.write(fakeMp4);
                }
            });
            server.createContext("/signed-stream", exchange -> {
                exchange.getResponseHeaders().add("Content-Type", "application/octet-stream");
                exchange.sendResponseHeaders(200, fakeWebm.length);
                try (OutputStream os = exchange.getResponseBody()) {
                    os.write(fakeWebm);
                }
            });
            server.createContext("/audio.mp3", exchange -> {
                exchange.getResponseHeaders().add("Content-Type", "audio/mpeg");
                exchange.sendResponseHeaders(200, fakeMp3.length);
                try (OutputStream os = exchange.getResponseBody()) {
                    os.write(fakeMp3);
                }
            });
            server.createContext("/captions.vtt", exchange -> {
                exchange.getResponseHeaders().add("Content-Type", "text/vtt");
                exchange.sendResponseHeaders(200, vttBytes.length);
                try (OutputStream os = exchange.getResponseBody()) {
                    os.write(vttBytes);
                }
            });
            server.createContext("/fake.mp4", exchange -> {
                exchange.getResponseHeaders().add("Content-Type", "application/octet-stream");
                exchange.sendResponseHeaders(200, htmlPage.length);
                try (OutputStream os = exchange.getResponseBody()) {
                    os.write(htmlPage);
                }
            });
            server.createContext("/private-recording.mp4", exchange -> {
                exchange.sendResponseHeaders(403, -1);
            });
            server.createContext("/loop", exchange -> {
                exchange.getResponseHeaders().add("Location", "/loop");
                exchange.sendResponseHeaders(302, -1);
            });
            server.createContext("/too-big.mp4", exchange -> {
                byte[] big = new byte[2 * 1024 * 1024];
                System.arraycopy(fakeMp4, 0, big, 0, fakeMp4.length);
                exchange.getResponseHeaders().add("Content-Type", "video/mp4");
                exchange.sendResponseHeaders(200, big.length);
                try (OutputStream os = exchange.getResponseBody()) {
                    os.write(big);
                }
            });
            server.start();
            int port = server.getAddress().getPort();
            String base = "http://127.0.0.1:" + port;

            RemoteMediaFetchService service = localTestService(1);

            // 1. Direct MP4
            RemoteMediaFetchService.RemoteFetchResult mp4Res = service.fetchAndStore(1L, 2L, base + "/video.mp4");
            assertThat(mp4Res.isCaption()).isFalse();
            assertThat(mp4Res.storedMedia().mediaType()).isEqualTo(MeetingMedia.MediaType.VIDEO);
            assertThat(mp4Res.storedMedia().contentType()).isEqualTo("video/mp4");
            assertThat(Files.exists(Path.of(mp4Res.storedMedia().storagePath()))).isTrue();

            // 2. WebM detected via magic bytes even when served as octet-stream without extension
            RemoteMediaFetchService.RemoteFetchResult webmRes = service.fetchAndStore(1L, 2L, base + "/signed-stream?token=abc");
            assertThat(webmRes.storedMedia().mediaType()).isEqualTo(MeetingMedia.MediaType.VIDEO);
            assertThat(webmRes.storedMedia().originalFilename()).endsWith(".webm");
            assertThat(webmRes.redactedUrl()).endsWith("?[REDACTED]");

            // 3. Direct MP3 audio
            RemoteMediaFetchService.RemoteFetchResult mp3Res = service.fetchAndStore(1L, 2L, base + "/audio.mp3");
            assertThat(mp3Res.storedMedia().mediaType()).isEqualTo(MeetingMedia.MediaType.AUDIO);
            assertThat(mp3Res.storedMedia().contentType()).isEqualTo("audio/mpeg");

            // 4. VTT caption stream
            RemoteMediaFetchService.RemoteFetchResult vttRes = service.fetchAndStore(1L, 2L, base + "/captions.vtt");
            assertThat(vttRes.isCaption()).isTrue();
            assertThat(vttRes.captionFormat()).isEqualTo("VTT");
            assertThat(vttRes.captionText()).contains("Let's ship the release");

            // 5. HTML masquerading as .mp4 rejected via magic bytes
            assertThatThrownBy(() -> service.fetchAndStore(1L, 2L, base + "/fake.mp4"))
                    .isInstanceOf(RemoteMediaFetchService.RemoteFetchException.class)
                    .hasMessageContaining("HTML web page");

            // 6. Private 403 recording rejected cleanly
            assertThatThrownBy(() -> service.fetchAndStore(1L, 2L, base + "/private-recording.mp4"))
                    .isInstanceOf(RemoteMediaFetchService.RemoteFetchException.class)
                    .hasMessageContaining("requires authentication");

            // 7. Redirect loop capped
            assertThatThrownBy(() -> service.fetchAndStore(1L, 2L, base + "/loop"))
                    .isInstanceOf(RemoteMediaFetchService.RemoteFetchException.class)
                    .hasMessageContaining("Too many redirects");

            // 8. Oversized file rejected before/during streaming
            assertThatThrownBy(() -> service.fetchAndStore(1L, 2L, base + "/too-big.mp4"))
                    .isInstanceOf(RemoteMediaFetchService.RemoteFetchException.class)
                    .hasMessageContaining("exceeds the maximum allowed size");
        } finally {
            server.stop(0);
        }
    }

    @Test
    @DisplayName("Should block redirects to private IP addresses when strict SSRF mode is enforced")
    void testRedirectSsrfCheck() throws IOException {
        RemoteMediaFetchService strict = new RemoteMediaFetchService(
                storageService,
                objectMapper,
                host -> new InetAddress[]{InetAddress.getLoopbackAddress()},
                true,
                false,
                5000,
                5000
        );
        assertThatThrownBy(() -> strict.validateSourceUrl("http://rebind.example.com/call.mp4"))
                .isInstanceOf(RemoteMediaFetchService.RemoteFetchException.class)
                .hasMessageContaining("restricted private, loopback, or metadata");
    }
}
