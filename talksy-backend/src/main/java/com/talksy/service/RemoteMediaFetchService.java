package com.talksy.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.talksy.entity.MeetingMedia;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.net.ssl.HandshakeCompletedListener;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSession;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.Socket;
import java.net.SocketAddress;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.net.URLDecoder;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Validates and safely downloads accessible meeting recordings or caption tracks from external HTTPS URLs.
 * Enforces SSRF defenses (scheme allowlist, credential stripping, DNS resolution + private/metadata IP blocking,
 * manual redirect re-validation, DNS-pinned TLS connections), response MIME/magic-byte verification,
 * and bounded streaming directly to isolated media storage.
 */
@Service
public class RemoteMediaFetchService {

    private static final Logger log = LoggerFactory.getLogger(RemoteMediaFetchService.class);

    private static final int MAX_URL_LENGTH = 2048;
    private static final int MAX_REDIRECTS = 5;
    private static final int DEFAULT_CONNECT_TIMEOUT_MS = 10_000;
    private static final int DEFAULT_READ_TIMEOUT_MS = 60_000;
    private static final long MAX_CAPTION_BYTES = 20L * 1024 * 1024;
    private static final int HEADER_SNIFF_BYTES = 64;
    private static final int STREAM_BUFFER_BYTES = 16 * 1024;

    private static final Set<String> SUPPORTED_CAPTION_EXTENSIONS = Set.of("vtt", "srt");

    private static final Set<String> REJECTED_WEB_CONTENT_TYPES = Set.of(
            "text/html",
            "application/xhtml+xml",
            "application/json",
            "application/xml",
            "text/xml",
            "text/javascript",
            "application/javascript",
            "application/pdf"
    );

    private static final Pattern CONTENT_DISPOSITION_FILENAME = Pattern.compile(
            "filename\\*?=(?:UTF-8''|\"?)([^\";\\r\\n]+)",
            Pattern.CASE_INSENSITIVE
    );

    @FunctionalInterface
    public interface DnsResolver {
        InetAddress[] resolve(String host) throws UnknownHostException;
    }

    public enum SourceProvider {
        DIRECT_HTTPS,
        YOUTUBE,
        GOOGLE_DRIVE,
        GOOGLE_MEET,
        ZOOM
    }

    public record ValidatedSourceUrl(
            String normalizedUrl,
            String redactedUrl,
            String urlSha256,
            SourceProvider provider,
            String suggestedFilename,
            MeetingMedia.MediaType suggestedMediaType,
            InetAddress pinnedAddress
    ) {}

    public record RemoteFetchResult(
            boolean isCaption,
            String captionText,
            String captionFormat,
            MediaStorageService.StoredMediaInfo storedMedia,
            SourceProvider provider,
            String redactedUrl,
            String metadataJson
    ) {}

    public static class RemoteFetchException extends RuntimeException {
        private final String errorCode;

        public RemoteFetchException(String errorCode, String message) {
            super(message);
            this.errorCode = errorCode;
        }

        public RemoteFetchException(String errorCode, String message, Throwable cause) {
            super(message, cause);
            this.errorCode = errorCode;
        }

        public String getErrorCode() {
            return errorCode;
        }
    }

    private final MediaStorageService mediaStorageService;
    private final ObjectMapper objectMapper;
    private final DnsResolver dnsResolver;
    private final boolean allowHttpForTesting;
    private final boolean allowPrivateAddressesForTesting;
    private final int connectTimeoutMs;
    private final int readTimeoutMs;

    @Autowired
    public RemoteMediaFetchService(
            MediaStorageService mediaStorageService,
            ObjectMapper objectMapper,
            @Value("${talksy.media.url-import.allow-http:false}") boolean allowHttpForTesting,
            @Value("${talksy.media.url-import.allow-private-addresses:false}") boolean allowPrivateAddressesForTesting,
            @Value("${talksy.media.url-import.connect-timeout-ms:10000}") int connectTimeoutMs,
            @Value("${talksy.media.url-import.read-timeout-ms:60000}") int readTimeoutMs
    ) {
        this(mediaStorageService, objectMapper, InetAddress::getAllByName,
                allowHttpForTesting, allowPrivateAddressesForTesting, connectTimeoutMs, readTimeoutMs);
    }

    public RemoteMediaFetchService(
            MediaStorageService mediaStorageService,
            ObjectMapper objectMapper,
            DnsResolver dnsResolver,
            boolean allowHttpForTesting,
            boolean allowPrivateAddressesForTesting,
            int connectTimeoutMs,
            int readTimeoutMs
    ) {
        this.mediaStorageService = mediaStorageService;
        this.objectMapper = objectMapper;
        this.dnsResolver = dnsResolver;
        this.allowHttpForTesting = allowHttpForTesting;
        this.allowPrivateAddressesForTesting = allowPrivateAddressesForTesting;
        this.connectTimeoutMs = connectTimeoutMs > 0 ? connectTimeoutMs : DEFAULT_CONNECT_TIMEOUT_MS;
        this.readTimeoutMs = readTimeoutMs > 0 ? readTimeoutMs : DEFAULT_READ_TIMEOUT_MS;
    }

    /**
     * Synchronously validates a submitted URL for format, supported provider, and SSRF safety before queuing async download.
     */
    public ValidatedSourceUrl validateSourceUrl(String rawUrl) {
        return validateHop(rawUrl);
    }

    /**
     * Streams a validated recording or caption file from the remote URL into isolated meeting storage.
     */
    public RemoteFetchResult fetchAndStore(Long workspaceId, Long meetingId, String rawUrl) {
        String nextUrl = rawUrl;
        int redirectCount = 0;

        while (true) {
            ValidatedSourceUrl hop = validateHop(nextUrl);
            HttpURLConnection conn = null;
            try {
                URI hopUri = URI.create(hop.normalizedUrl());
                conn = openPinnedConnection(hopUri, hop.pinnedAddress());

                int status = conn.getResponseCode();
                if (isRedirectStatus(status)) {
                    String location = conn.getHeaderField("Location");
                    conn.disconnect();
                    conn = null;

                    if (location == null || location.isBlank()) {
                        throw new RemoteFetchException("FETCH_FAILED", "Remote server returned redirect without Location header.");
                    }
                    redirectCount++;
                    if (redirectCount > MAX_REDIRECTS) {
                        throw new RemoteFetchException("REDIRECT_LIMIT_EXCEEDED", "Too many redirects while resolving recording URL.");
                    }
                    URI resolvedRedirect = hopUri.resolve(location.trim());
                    nextUrl = resolvedRedirect.toString();
                    continue;
                }

                if (status == HttpURLConnection.HTTP_UNAUTHORIZED || status == HttpURLConnection.HTTP_FORBIDDEN) {
                    throw new RemoteFetchException(
                            "AUTH_REQUIRED",
                            "The recording URL requires authentication or access permission (HTTP " + status + "). "
                                    + "Use a publicly accessible direct media link or download the recording and upload it directly."
                    );
                }
                if (status == HttpURLConnection.HTTP_NOT_FOUND || status == HttpURLConnection.HTTP_GONE) {
                    throw new RemoteFetchException(
                            "MEDIA_NOT_FOUND",
                            "No accessible recording was found at that URL (HTTP " + status + ")."
                    );
                }
                if (status < 200 || status >= 300) {
                    throw new RemoteFetchException(
                            "FETCH_FAILED",
                            "Failed to download recording from URL (HTTP " + status + ")."
                    );
                }

                long declaredLength = conn.getContentLengthLong();
                long maxAllowedBytes = mediaStorageService.getMaxFileSizeBytes();
                if (declaredLength > maxAllowedBytes) {
                    throw new RemoteFetchException(
                            "CONTENT_TOO_LARGE",
                            "Remote recording exceeds the maximum allowed size of " + (maxAllowedBytes / (1024 * 1024)) + " MB."
                    );
                }

                String rawContentType = conn.getContentType();
                String baseContentType = normalizeMimeType(rawContentType);
                if (baseContentType != null && REJECTED_WEB_CONTENT_TYPES.contains(baseContentType)) {
                    throw new RemoteFetchException(
                            "UNSUPPORTED_CONTENT_TYPE",
                            "URL returned non-media content (" + baseContentType + ") instead of a direct audio/video recording."
                    );
                }

                String dispositionFilename = extractDispositionFilename(conn.getHeaderField("Content-Disposition"));
                String candidateFilename = dispositionFilename != null ? dispositionFilename : hop.suggestedFilename();
                String candidateExt = extractExtension(candidateFilename);

                if (isCaptionResponse(baseContentType, candidateExt)) {
                    String captionFormat = "srt".equals(candidateExt) || "application/x-subrip".equals(baseContentType) ? "SRT" : "VTT";
                    String captionText = readBoundedCaptionText(conn.getInputStream());
                    if (looksLikeHtmlOrScript(captionText.getBytes(StandardCharsets.UTF_8), captionText.length())) {
                        throw new RemoteFetchException(
                                "UNSUPPORTED_CONTENT_TYPE",
                                "URL returned HTML or markup instead of a valid VTT/SRT caption track."
                        );
                    }
                    String metadataJson = buildMetadataJson(hop.provider(), hopUri.getHost(), baseContentType,
                            (long) captionText.getBytes(StandardCharsets.UTF_8).length, redirectCount, candidateFilename);
                    return new RemoteFetchResult(true, captionText, captionFormat, null, hop.provider(), hop.redactedUrl(), metadataJson);
                }

                validateMediaContentType(baseContentType);

                Path tempPath = mediaStorageService.allocateTempDownloadPath(workspaceId, meetingId);
                try {
                    StreamDownloadOutcome outcome = streamMediaToTempFile(conn.getInputStream(), tempPath, maxAllowedBytes);
                    ResolvedMediaFormat resolvedFormat = resolveAndValidateFormat(
                            outcome.headerBytes(), outcome.headerLength(), baseContentType, candidateFilename);

                    String finalFilename = ensureFilenameExtension(candidateFilename, resolvedFormat.extension());
                    MediaStorageService.StoredMediaInfo storedMedia = mediaStorageService.finalizeDownloadedMedia(
                            workspaceId,
                            meetingId,
                            tempPath,
                            finalFilename,
                            resolvedFormat.mediaType(),
                            resolvedFormat.contentType(),
                            outcome.totalBytes(),
                            outcome.sha256Hex()
                    );

                    String metadataJson = buildMetadataJson(
                            hop.provider(),
                            hopUri.getHost(),
                            storedMedia.contentType(),
                            storedMedia.fileSize(),
                            redirectCount,
                            storedMedia.originalFilename()
                    );
                    return new RemoteFetchResult(false, null, null, storedMedia, hop.provider(), hop.redactedUrl(), metadataJson);
                } catch (RuntimeException e) {
                    try { Files.deleteIfExists(tempPath); } catch (IOException ignored) {}
                    throw e;
                }
            } catch (RemoteFetchException e) {
                throw e;
            } catch (IOException e) {
                throw new RemoteFetchException("FETCH_FAILED", "Failed while fetching recording from URL: " + e.getMessage(), e);
            } finally {
                if (conn != null) {
                    conn.disconnect();
                }
            }
        }
    }

    private ValidatedSourceUrl validateHop(String rawUrl) {
        if (rawUrl == null || rawUrl.isBlank()) {
            throw new RemoteFetchException("INVALID_URL", "Recording URL cannot be blank.");
        }
        String trimmed = rawUrl.trim();
        if (trimmed.length() > MAX_URL_LENGTH) {
            throw new RemoteFetchException("INVALID_URL", "Recording URL exceeds maximum length of " + MAX_URL_LENGTH + " characters.");
        }

        URI uri;
        try {
            uri = new URI(trimmed);
        } catch (URISyntaxException e) {
            throw new RemoteFetchException("INVALID_URL", "Invalid recording URL format. Please enter a valid https:// URL.", e);
        }

        String scheme = uri.getScheme() != null ? uri.getScheme().toLowerCase(Locale.ROOT) : "";
        if (!"https".equals(scheme) && !(allowHttpForTesting && "http".equals(scheme))) {
            if ("http".equals(scheme)) {
                throw new RemoteFetchException("INVALID_URL", "Only HTTPS recording URLs are supported for security.");
            }
            throw new RemoteFetchException("INVALID_URL", "Unsupported URL scheme '" + scheme + "'. Use an https:// recording URL.");
        }

        if (uri.getRawUserInfo() != null) {
            throw new RemoteFetchException("INVALID_URL", "URLs with embedded credentials are not allowed.");
        }

        String rawHost = uri.getHost();
        if (rawHost == null || rawHost.isBlank()) {
            throw new RemoteFetchException("INVALID_URL", "Recording URL must include a valid hostname.");
        }
        String normalizedHost = rawHost.toLowerCase(Locale.ROOT);
        if (normalizedHost.endsWith(".")) {
            normalizedHost = normalizedHost.substring(0, normalizedHost.length() - 1);
        }

        validatePort(scheme, uri.getPort());

        SourceProvider provider = classifyProvider(normalizedHost);
        validateProviderSupport(provider, uri);

        InetAddress pinnedAddress = resolveAndVerifyAddresses(normalizedHost);

        URI canonicalUri;
        try {
            canonicalUri = new URI(
                    scheme,
                    null,
                    normalizedHost,
                    uri.getPort(),
                    uri.getRawPath(),
                    uri.getRawQuery(),
                    null
            );
        } catch (URISyntaxException e) {
            canonicalUri = uri;
        }

        String normalizedUrl = canonicalUri.toString();
        String redactedUrl = redactUrl(canonicalUri);
        String urlSha256 = sha256Hex(normalizedUrl);
        String suggestedFilename = extractFilenameFromPath(uri.getRawPath());
        String ext = extractExtension(suggestedFilename);
        MeetingMedia.MediaType suggestedMediaType = mediaStorageService.isSupportedAudioExtension(ext)
                ? MeetingMedia.MediaType.AUDIO
                : MeetingMedia.MediaType.VIDEO;

        return new ValidatedSourceUrl(normalizedUrl, redactedUrl, urlSha256, provider, suggestedFilename, suggestedMediaType, pinnedAddress);
    }

    private void validatePort(String scheme, int port) {
        if (port == -1) return;
        if (allowPrivateAddressesForTesting) return;
        if ("https".equals(scheme) && (port == 443 || port == 8443)) return;
        throw new RemoteFetchException("INVALID_URL", "Port " + port + " is not permitted for remote recording URLs.");
    }

    SourceProvider classifyProvider(String host) {
        if (host.equals("youtu.be")
                || host.equals("youtube.com")
                || host.endsWith(".youtube.com")
                || host.equals("youtube-nocookie.com")
                || host.endsWith(".youtube-nocookie.com")) {
            return SourceProvider.YOUTUBE;
        }
        if (host.equals("drive.google.com") || host.equals("docs.google.com")) {
            return SourceProvider.GOOGLE_DRIVE;
        }
        if (host.equals("meet.google.com")) {
            return SourceProvider.GOOGLE_MEET;
        }
        if (host.equals("zoom.us") || host.endsWith(".zoom.us")) {
            return SourceProvider.ZOOM;
        }
        return SourceProvider.DIRECT_HTTPS;
    }

    private void validateProviderSupport(SourceProvider provider, URI uri) {
        String path = uri.getPath() != null ? uri.getPath().toLowerCase(Locale.ROOT) : "";
        switch (provider) {
            case YOUTUBE -> throw new RemoteFetchException(
                    "UNSUPPORTED_PROVIDER",
                    "YouTube web URLs are not supported directly because YouTube does not expose an unauthenticated direct media file and no external YouTube downloader is enabled. Download the media file and upload it via Upload Recording, or provide a direct HTTPS media URL."
            );
            case GOOGLE_MEET -> throw new RemoteFetchException(
                    "UNSUPPORTED_PROVIDER",
                    "Google Meet links point to live meeting rooms or protected Workspace files, not public direct media streams. Export the recording MP4 or transcript from Google Drive and upload it, or provide a direct HTTPS media URL."
            );
            case GOOGLE_DRIVE -> throw new RemoteFetchException(
                    "UNSUPPORTED_PROVIDER",
                    "Google Drive share links require Google authentication or HTML confirmation pages and are not supported directly without a Google Drive integration. Download the file and upload it via Upload Recording, or provide a direct HTTPS media URL."
            );
            case ZOOM -> {
                String ext = extractExtension(extractFilenameFromPath(path));
                boolean isDirectMediaExt = mediaStorageService.isSupportedAudioExtension(ext)
                        || mediaStorageService.isSupportedVideoExtension(ext)
                        || SUPPORTED_CAPTION_EXTENSIONS.contains(ext);
                if (!isDirectMediaExt) {
                    throw new RemoteFetchException(
                            "UNSUPPORTED_PROVIDER",
                            "Zoom web and cloud recording share pages require Zoom authentication or passcode verification and cannot be fetched directly without a Zoom integration. Download the MP4/M4A file from Zoom and upload it via Upload Recording, or provide a direct CDN media file URL."
                    );
                }
            }
            case DIRECT_HTTPS -> {
                // Allowed; verified via SSRF IP checks and response Content-Type / magic-byte inspection.
            }
        }
    }

    private InetAddress resolveAndVerifyAddresses(String host) {
        if (!allowPrivateAddressesForTesting) {
            if (host.equals("localhost")
                    || host.endsWith(".localhost")
                    || host.endsWith(".local")
                    || host.endsWith(".internal")) {
                throw new RemoteFetchException(
                        "SSRF_BLOCKED",
                        "Recording URL hostname '" + host + "' is not permitted because local and internal hostnames are blocked."
                );
            }
        }

        InetAddress[] addresses;
        try {
            addresses = dnsResolver.resolve(host);
        } catch (UnknownHostException e) {
            throw new RemoteFetchException("FETCH_FAILED", "Could not resolve hostname '" + host + "'.", e);
        }

        if (addresses == null || addresses.length == 0) {
            throw new RemoteFetchException("FETCH_FAILED", "No network address found for hostname '" + host + "'.");
        }

        if (!allowPrivateAddressesForTesting) {
            for (InetAddress address : addresses) {
                if (isBlockedNetworkAddress(address)) {
                    throw new RemoteFetchException(
                            "SSRF_BLOCKED",
                            "Recording URL resolves to a restricted private, loopback, or metadata network address."
                    );
                }
            }
        }

        return addresses[0];
    }

    static boolean isBlockedNetworkAddress(InetAddress address) {
        if (address == null) return true;
        if (address.isAnyLocalAddress()
                || address.isLoopbackAddress()
                || address.isLinkLocalAddress()
                || address.isSiteLocalAddress()
                || address.isMulticastAddress()) {
            return true;
        }

        byte[] bytes = address.getAddress();
        if (bytes.length == 4) {
            int b0 = bytes[0] & 0xFF;
            int b1 = bytes[1] & 0xFF;
            if (b0 == 0) return true;
            if (b0 == 10) return true;
            if (b0 == 100 && b1 >= 64 && b1 <= 127) return true;
            if (b0 == 127) return true;
            if (b0 == 169 && b1 == 254) return true;
            if (b0 == 172 && b1 >= 16 && b1 <= 31) return true;
            if (b0 == 192 && b1 == 0 && (bytes[2] & 0xFF) == 0) return true;
            if (b0 == 192 && b1 == 168) return true;
            if (b0 == 198 && (b1 == 18 || b1 == 19)) return true;
            if (b0 == 255 && b1 == 255 && (bytes[2] & 0xFF) == 255 && (bytes[3] & 0xFF) == 255) return true;
            return false;
        }

        if (bytes.length == 16) {
            int b0 = bytes[0] & 0xFF;
            int b1 = bytes[1] & 0xFF;
            if ((b0 & 0xFE) == 0xFC) return true;
            if (b0 == 0xFE && (b1 & 0xC0) == 0xC0) return true;
            boolean allZeroPrefix = true;
            for (int i = 0; i < 15; i++) {
                if (bytes[i] != 0) {
                    allZeroPrefix = false;
                    break;
                }
            }
            if (allZeroPrefix && ((bytes[15] & 0xFF) == 0 || (bytes[15] & 0xFF) == 1)) return true;
            boolean ipv4MappedPrefix = true;
            for (int i = 0; i < 10; i++) {
                if (bytes[i] != 0) {
                    ipv4MappedPrefix = false;
                    break;
                }
            }
            if (ipv4MappedPrefix && (bytes[10] & 0xFF) == 0xFF && (bytes[11] & 0xFF) == 0xFF) {
                byte[] ipv4 = new byte[4];
                System.arraycopy(bytes, 12, ipv4, 0, 4);
                try {
                    return isBlockedNetworkAddress(InetAddress.getByAddress(ipv4));
                } catch (UnknownHostException ignored) {
                    return true;
                }
            }
        }
        return false;
    }

    private HttpURLConnection openPinnedConnection(URI uri, InetAddress pinnedAddress) throws IOException {
        URL url = uri.toURL();
        HttpURLConnection conn = (HttpURLConnection) url.openConnection(Proxy.NO_PROXY);
        conn.setInstanceFollowRedirects(false);
        conn.setConnectTimeout(connectTimeoutMs);
        conn.setReadTimeout(readTimeoutMs);
        conn.setRequestMethod("GET");
        conn.setRequestProperty("User-Agent", "Talksy-MediaFetcher/1.0");
        conn.setRequestProperty("Accept", "video/*,audio/*,text/vtt,application/x-subrip,application/octet-stream;q=0.9,*/*;q=0.1");

        if (conn instanceof HttpsURLConnection httpsConn) {
            int port = uri.getPort() > 0 ? uri.getPort() : 443;
            httpsConn.setSSLSocketFactory(new PinnedSSLSocketFactory(
                    (SSLSocketFactory) SSLSocketFactory.getDefault(),
                    pinnedAddress,
                    uri.getHost(),
                    port
            ));
        }
        return conn;
    }

    private boolean isRedirectStatus(int status) {
        return status == HttpURLConnection.HTTP_MOVED_PERM
                || status == HttpURLConnection.HTTP_MOVED_TEMP
                || status == HttpURLConnection.HTTP_SEE_OTHER
                || status == 307
                || status == 308;
    }

    private String normalizeMimeType(String rawContentType) {
        if (rawContentType == null || rawContentType.isBlank()) return null;
        int semi = rawContentType.indexOf(';');
        String base = (semi >= 0 ? rawContentType.substring(0, semi) : rawContentType).trim().toLowerCase(Locale.ROOT);
        return base.isEmpty() ? null : base;
    }

    private boolean isCaptionResponse(String baseContentType, String extension) {
        if ("text/vtt".equals(baseContentType) || "application/x-subrip".equals(baseContentType)) {
            return true;
        }
        return SUPPORTED_CAPTION_EXTENSIONS.contains(extension)
                && (baseContentType == null || "text/plain".equals(baseContentType) || "application/octet-stream".equals(baseContentType));
    }

    private void validateMediaContentType(String baseContentType) {
        if (baseContentType == null) return;
        if (baseContentType.startsWith("video/")
                || baseContentType.startsWith("audio/")
                || "application/octet-stream".equals(baseContentType)
                || "binary/octet-stream".equals(baseContentType)
                || "application/force-download".equals(baseContentType)
                || "application/ogg".equals(baseContentType)) {
            return;
        }
        throw new RemoteFetchException(
                "UNSUPPORTED_CONTENT_TYPE",
                "URL returned unsupported Content-Type '" + baseContentType + "'. Expected an audio or video stream."
        );
    }

    private String readBoundedCaptionText(InputStream in) throws IOException {
        try (InputStream input = in;
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[STREAM_BUFFER_BYTES];
            long total = 0;
            int read;
            while ((read = input.read(buf)) != -1) {
                total += read;
                if (total > MAX_CAPTION_BYTES) {
                    throw new RemoteFetchException("CONTENT_TOO_LARGE", "Remote caption track exceeds maximum allowed size.");
                }
                out.write(buf, 0, read);
            }
            if (total == 0) {
                throw new RemoteFetchException("FETCH_FAILED", "Remote caption track was empty.");
            }
            return out.toString(StandardCharsets.UTF_8);
        }
    }

    private record StreamDownloadOutcome(long totalBytes, String sha256Hex, byte[] headerBytes, int headerLength) {}

    private StreamDownloadOutcome streamMediaToTempFile(InputStream in, Path tempPath, long maxBytes) throws IOException {
        MessageDigest md;
        try {
            md = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 algorithm not available", e);
        }

        byte[] header = new byte[HEADER_SNIFF_BYTES];
        int headerLength = 0;
        long totalBytes = 0;

        try (InputStream input = in;
             OutputStream fileOut = Files.newOutputStream(tempPath);
             DigestOutputStream digestOut = new DigestOutputStream(fileOut, md)) {
            byte[] buf = new byte[STREAM_BUFFER_BYTES];
            int read;
            while ((read = input.read(buf)) != -1) {
                totalBytes += read;
                if (totalBytes > maxBytes) {
                    throw new RemoteFetchException(
                            "CONTENT_TOO_LARGE",
                            "Remote recording exceeds the maximum allowed size of " + (maxBytes / (1024 * 1024)) + " MB."
                    );
                }
                if (headerLength < HEADER_SNIFF_BYTES) {
                    int toCopy = Math.min(read, HEADER_SNIFF_BYTES - headerLength);
                    System.arraycopy(buf, 0, header, headerLength, toCopy);
                    headerLength += toCopy;
                }
                digestOut.write(buf, 0, read);
            }
        }

        if (totalBytes == 0) {
            throw new RemoteFetchException("FETCH_FAILED", "Remote recording URL returned an empty response (0 bytes).");
        }

        return new StreamDownloadOutcome(totalBytes, HexFormat.of().formatHex(md.digest()), header, headerLength);
    }

    private record ResolvedMediaFormat(String extension, MeetingMedia.MediaType mediaType, String contentType) {}

    private ResolvedMediaFormat resolveAndValidateFormat(
            byte[] header, int len, String baseContentType, String candidateFilename
    ) {
        if (looksLikeHtmlOrScript(header, len)) {
            throw new RemoteFetchException(
                    "INVALID_MEDIA_SIGNATURE",
                    "URL response looks like an HTML web page or script rather than a valid audio/video recording."
            );
        }

        ResolvedMediaFormat byMagic = detectFormatFromMagicBytes(header, len);
        if (byMagic != null) {
            return byMagic;
        }

        String ext = extractExtension(candidateFilename);
        if (mediaStorageService.isSupportedVideoExtension(ext)) {
            return new ResolvedMediaFormat(ext, MeetingMedia.MediaType.VIDEO,
                    baseContentType != null && baseContentType.startsWith("video/") ? baseContentType : "video/" + ext);
        }
        if (mediaStorageService.isSupportedAudioExtension(ext)) {
            return new ResolvedMediaFormat(ext, MeetingMedia.MediaType.AUDIO,
                    baseContentType != null && baseContentType.startsWith("audio/") ? baseContentType : "audio/" + ext);
        }

        if (baseContentType != null) {
            if (baseContentType.contains("webm")) return new ResolvedMediaFormat("webm", MeetingMedia.MediaType.VIDEO, baseContentType);
            if (baseContentType.contains("mp4")) return new ResolvedMediaFormat("mp4", MeetingMedia.MediaType.VIDEO, baseContentType);
            if (baseContentType.contains("quicktime")) return new ResolvedMediaFormat("mov", MeetingMedia.MediaType.VIDEO, baseContentType);
            if (baseContentType.contains("matroska")) return new ResolvedMediaFormat("mkv", MeetingMedia.MediaType.VIDEO, baseContentType);
            if (baseContentType.contains("mpeg") || baseContentType.contains("mp3")) return new ResolvedMediaFormat("mp3", MeetingMedia.MediaType.AUDIO, baseContentType);
            if (baseContentType.contains("wav")) return new ResolvedMediaFormat("wav", MeetingMedia.MediaType.AUDIO, baseContentType);
            if (baseContentType.contains("ogg")) return new ResolvedMediaFormat("ogg", MeetingMedia.MediaType.AUDIO, baseContentType);
            if (baseContentType.contains("flac")) return new ResolvedMediaFormat("flac", MeetingMedia.MediaType.AUDIO, baseContentType);
            if (baseContentType.contains("aac") || baseContentType.contains("m4a")) return new ResolvedMediaFormat("m4a", MeetingMedia.MediaType.AUDIO, baseContentType);
        }

        throw new RemoteFetchException(
                "INVALID_MEDIA_SIGNATURE",
                "Could not verify a supported audio/video container (MP4, WebM, MOV, MKV, AVI, MP3, WAV, M4A, OGG, FLAC, AAC) from the remote URL."
        );
    }

    private boolean looksLikeHtmlOrScript(byte[] header, int len) {
        if (len <= 0) return false;
        String prefix = new String(header, 0, Math.min(len, HEADER_SNIFF_BYTES), StandardCharsets.UTF_8)
                .trim()
                .toLowerCase(Locale.ROOT);
        return prefix.startsWith("<!doctype")
                || prefix.startsWith("<html")
                || prefix.startsWith("<head")
                || prefix.startsWith("<body")
                || prefix.startsWith("<script")
                || prefix.startsWith("<?xml")
                || prefix.startsWith("{\"")
                || prefix.startsWith("[{");
    }

    private ResolvedMediaFormat detectFormatFromMagicBytes(byte[] h, int len) {
        if (len >= 12 && h[4] == 'f' && h[5] == 't' && h[6] == 'y' && h[7] == 'p') {
            String brand = new String(h, 8, 4, StandardCharsets.US_ASCII);
            if ("M4A ".equals(brand) || "M4B ".equals(brand)) {
                return new ResolvedMediaFormat("m4a", MeetingMedia.MediaType.AUDIO, "audio/mp4");
            }
            if ("qt  ".equals(brand)) {
                return new ResolvedMediaFormat("mov", MeetingMedia.MediaType.VIDEO, "video/quicktime");
            }
            return new ResolvedMediaFormat("mp4", MeetingMedia.MediaType.VIDEO, "video/mp4");
        }
        if (len >= 8 && h[4] == 'm' && h[5] == 'o' && h[6] == 'o' && h[7] == 'v') {
            return new ResolvedMediaFormat("mov", MeetingMedia.MediaType.VIDEO, "video/quicktime");
        }
        if (len >= 4 && (h[0] & 0xFF) == 0x1A && (h[1] & 0xFF) == 0x45 && (h[2] & 0xFF) == 0xDF && (h[3] & 0xFF) == 0xA3) {
            String asciiHeader = new String(h, 0, len, StandardCharsets.US_ASCII).toLowerCase(Locale.ROOT);
            if (asciiHeader.contains("matroska")) {
                return new ResolvedMediaFormat("mkv", MeetingMedia.MediaType.VIDEO, "video/x-matroska");
            }
            return new ResolvedMediaFormat("webm", MeetingMedia.MediaType.VIDEO, "video/webm");
        }
        if (len >= 12 && h[0] == 'R' && h[1] == 'I' && h[2] == 'F' && h[3] == 'F') {
            String fourCc = new String(h, 8, 4, StandardCharsets.US_ASCII);
            if ("WAVE".equals(fourCc)) {
                return new ResolvedMediaFormat("wav", MeetingMedia.MediaType.AUDIO, "audio/wav");
            }
            if ("AVI ".equals(fourCc)) {
                return new ResolvedMediaFormat("avi", MeetingMedia.MediaType.VIDEO, "video/x-msvideo");
            }
        }
        if (len >= 4 && h[0] == 'O' && h[1] == 'g' && h[2] == 'g' && h[3] == 'S') {
            return new ResolvedMediaFormat("ogg", MeetingMedia.MediaType.AUDIO, "audio/ogg");
        }
        if (len >= 4 && h[0] == 'f' && h[1] == 'L' && h[2] == 'a' && h[3] == 'C') {
            return new ResolvedMediaFormat("flac", MeetingMedia.MediaType.AUDIO, "audio/flac");
        }
        if ((len >= 3 && h[0] == 'I' && h[1] == 'D' && h[2] == '3')
                || (len >= 2 && (h[0] & 0xFF) == 0xFF && ((h[1] & 0xE6) == 0xE2))) {
            return new ResolvedMediaFormat("mp3", MeetingMedia.MediaType.AUDIO, "audio/mpeg");
        }
        if (len >= 2 && (h[0] & 0xFF) == 0xFF && ((h[1] & 0xF6) == 0xF0)) {
            return new ResolvedMediaFormat("aac", MeetingMedia.MediaType.AUDIO, "audio/aac");
        }
        return null;
    }

    private String extractDispositionFilename(String header) {
        if (header == null || header.isBlank()) return null;
        Matcher m = CONTENT_DISPOSITION_FILENAME.matcher(header);
        if (!m.find()) return null;
        String raw = m.group(1).replaceAll("\"", "").trim();
        if (raw.isEmpty()) return null;
        try {
            raw = URLDecoder.decode(raw, StandardCharsets.UTF_8);
        } catch (IllegalArgumentException ignored) {}
        int slash = Math.max(raw.lastIndexOf('/'), raw.lastIndexOf('\\'));
        return slash >= 0 ? raw.substring(slash + 1) : raw;
    }

    private String extractFilenameFromPath(String rawPath) {
        if (rawPath == null || rawPath.isBlank() || "/".equals(rawPath)) {
            return "remote-recording.mp4";
        }
        int slash = rawPath.lastIndexOf('/');
        String segment = slash >= 0 ? rawPath.substring(slash + 1) : rawPath;
        if (segment.isBlank()) {
            return "remote-recording.mp4";
        }
        try {
            segment = URLDecoder.decode(segment, StandardCharsets.UTF_8);
        } catch (IllegalArgumentException ignored) {}
        return segment;
    }

    private String ensureFilenameExtension(String candidateFilename, String ext) {
        String existingExt = extractExtension(candidateFilename);
        if (mediaStorageService.isSupportedAudioExtension(existingExt)
                || mediaStorageService.isSupportedVideoExtension(existingExt)) {
            return candidateFilename;
        }
        String base = (candidateFilename != null && !candidateFilename.isBlank())
                ? candidateFilename
                : "remote-recording";
        return base + "." + ext;
    }

    private String extractExtension(String filename) {
        if (filename == null) return "";
        int dot = filename.lastIndexOf('.');
        if (dot < 0 || dot == filename.length() - 1) return "";
        return filename.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    private String buildMetadataJson(
            SourceProvider provider,
            String host,
            String contentType,
            Long contentLength,
            int redirectCount,
            String resolvedFilename
    ) {
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("provider", provider.name());
        metadata.put("host", host);
        metadata.put("contentType", contentType);
        metadata.put("contentLength", contentLength);
        metadata.put("redirectCount", redirectCount);
        metadata.put("resolvedFilename", resolvedFilename);
        try {
            return objectMapper.writeValueAsString(metadata);
        } catch (Exception e) {
            log.warn("Failed to serialize remote media metadata JSON: {}", e.getMessage());
            return null;
        }
    }

    static String redactUrl(URI uri) {
        if (uri == null) return null;
        StringBuilder sb = new StringBuilder();
        sb.append(uri.getScheme()).append("://").append(uri.getHost());
        if (uri.getPort() > 0 && uri.getPort() != 443 && uri.getPort() != 80) {
            sb.append(":").append(uri.getPort());
        }
        if (uri.getRawPath() != null && !uri.getRawPath().isEmpty()) {
            sb.append(uri.getRawPath());
        }
        if (uri.getRawQuery() != null && !uri.getRawQuery().isEmpty()) {
            sb.append("?[REDACTED]");
        }
        return sb.toString();
    }

    private String sha256Hex(String value) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 algorithm not available", e);
        }
    }

    /**
     * SSLSocketFactory that connects TCP directly to the already-verified InetAddress while preserving
     * original SNI hostname for certificate and hostname verification (mitigating DNS rebinding).
     */
    private static final class PinnedSSLSocketFactory extends SSLSocketFactory {
        private final SSLSocketFactory delegate;
        private final InetAddress pinnedAddress;
        private final String sniHost;
        private final int port;

        private PinnedSSLSocketFactory(SSLSocketFactory delegate, InetAddress pinnedAddress, String sniHost, int port) {
            this.delegate = delegate;
            this.pinnedAddress = pinnedAddress;
            this.sniHost = sniHost;
            this.port = port;
        }

        @Override
        public String[] getDefaultCipherSuites() {
            return delegate.getDefaultCipherSuites();
        }

        @Override
        public String[] getSupportedCipherSuites() {
            return delegate.getSupportedCipherSuites();
        }

        @Override
        public Socket createSocket() {
            return new DeferredPinnedSSLSocket(delegate, pinnedAddress, sniHost, port);
        }

        @Override
        public Socket createSocket(Socket s, String host, int port, boolean autoClose) throws IOException {
            return delegate.createSocket(s, sniHost, port, autoClose);
        }

        @Override
        public Socket createSocket(String host, int port) throws IOException {
            Socket raw = new Socket();
            raw.connect(new InetSocketAddress(pinnedAddress, port), DEFAULT_CONNECT_TIMEOUT_MS);
            return delegate.createSocket(raw, sniHost, port, true);
        }

        @Override
        public Socket createSocket(String host, int port, InetAddress localHost, int localPort) throws IOException {
            Socket raw = new Socket();
            raw.bind(new InetSocketAddress(localHost, localPort));
            raw.connect(new InetSocketAddress(pinnedAddress, port), DEFAULT_CONNECT_TIMEOUT_MS);
            return delegate.createSocket(raw, sniHost, port, true);
        }

        @Override
        public Socket createSocket(InetAddress address, int port) throws IOException {
            Socket raw = new Socket();
            raw.connect(new InetSocketAddress(pinnedAddress, port), DEFAULT_CONNECT_TIMEOUT_MS);
            return delegate.createSocket(raw, sniHost, port, true);
        }

        @Override
        public Socket createSocket(InetAddress address, int port, InetAddress localAddress, int localPort) throws IOException {
            Socket raw = new Socket();
            raw.bind(new InetSocketAddress(localAddress, localPort));
            raw.connect(new InetSocketAddress(pinnedAddress, port), DEFAULT_CONNECT_TIMEOUT_MS);
            return delegate.createSocket(raw, sniHost, port, true);
        }
    }

    /**
     * Minimal deferred SSLSocket used by HttpsURLConnection's connect(endpoint, timeout) sequence
     * so TCP connects strictly to the pre-validated IP while TLS validates SNI against sniHost.
     */
    private static final class DeferredPinnedSSLSocket extends SSLSocket {
        private final SSLSocketFactory delegate;
        private final InetAddress pinnedAddress;
        private final String sniHost;
        private final int targetPort;
        private final Socket rawSocket = new Socket();
        private volatile SSLSocket sslSocket;

        private DeferredPinnedSSLSocket(SSLSocketFactory delegate, InetAddress pinnedAddress, String sniHost, int targetPort) {
            this.delegate = delegate;
            this.pinnedAddress = pinnedAddress;
            this.sniHost = sniHost;
            this.targetPort = targetPort;
        }

        @Override
        public void connect(SocketAddress endpoint) throws IOException {
            connect(endpoint, 0);
        }

        @Override
        public void connect(SocketAddress endpoint, int timeout) throws IOException {
            int port = targetPort;
            if (endpoint instanceof InetSocketAddress isa && isa.getPort() > 0) {
                port = isa.getPort();
            }
            rawSocket.connect(new InetSocketAddress(pinnedAddress, port), timeout);
            SSLSocket created = (SSLSocket) delegate.createSocket(rawSocket, sniHost, port, true);
            SSLParameters params = created.getSSLParameters();
            params.setEndpointIdentificationAlgorithm("HTTPS");
            created.setSSLParameters(params);
            this.sslSocket = created;
        }

        private SSLSocket requireSsl() {
            if (sslSocket == null) {
                throw new IllegalStateException("Pinned SSL socket is not connected yet");
            }
            return sslSocket;
        }

        @Override public void bind(SocketAddress bindpoint) throws IOException { rawSocket.bind(bindpoint); }
        @Override public InetAddress getInetAddress() { return sslSocket != null ? sslSocket.getInetAddress() : pinnedAddress; }
        @Override public InetAddress getLocalAddress() { return sslSocket != null ? sslSocket.getLocalAddress() : rawSocket.getLocalAddress(); }
        @Override public int getPort() { return targetPort; }
        @Override public int getLocalPort() { return sslSocket != null ? sslSocket.getLocalPort() : rawSocket.getLocalPort(); }
        @Override public SocketAddress getRemoteSocketAddress() { return sslSocket != null ? sslSocket.getRemoteSocketAddress() : new InetSocketAddress(pinnedAddress, targetPort); }
        @Override public SocketAddress getLocalSocketAddress() { return sslSocket != null ? sslSocket.getLocalSocketAddress() : rawSocket.getLocalSocketAddress(); }
        @Override public InputStream getInputStream() throws IOException { return requireSsl().getInputStream(); }
        @Override public OutputStream getOutputStream() throws IOException { return requireSsl().getOutputStream(); }
        @Override public void setSoTimeout(int timeout) throws java.net.SocketException { if (sslSocket != null) sslSocket.setSoTimeout(timeout); else rawSocket.setSoTimeout(timeout); }
        @Override public int getSoTimeout() throws java.net.SocketException { return sslSocket != null ? sslSocket.getSoTimeout() : rawSocket.getSoTimeout(); }
        @Override public synchronized void close() throws IOException { if (sslSocket != null) sslSocket.close(); else rawSocket.close(); }
        @Override public boolean isConnected() { return sslSocket != null ? sslSocket.isConnected() : rawSocket.isConnected(); }
        @Override public boolean isClosed() { return sslSocket != null ? sslSocket.isClosed() : rawSocket.isClosed(); }

        @Override public String[] getSupportedCipherSuites() { return delegate.getSupportedCipherSuites(); }
        @Override public String[] getEnabledCipherSuites() { return sslSocket != null ? sslSocket.getEnabledCipherSuites() : delegate.getDefaultCipherSuites(); }
        @Override public void setEnabledCipherSuites(String[] suites) { if (sslSocket != null) sslSocket.setEnabledCipherSuites(suites); }
        @Override public String[] getSupportedProtocols() { return requireSsl().getSupportedProtocols(); }
        @Override public String[] getEnabledProtocols() { return requireSsl().getEnabledProtocols(); }
        @Override public void setEnabledProtocols(String[] protocols) { if (sslSocket != null) sslSocket.setEnabledProtocols(protocols); }
        @Override public SSLSession getSession() { return requireSsl().getSession(); }
        @Override public void addHandshakeCompletedListener(HandshakeCompletedListener listener) { requireSsl().addHandshakeCompletedListener(listener); }
        @Override public void removeHandshakeCompletedListener(HandshakeCompletedListener listener) { if (sslSocket != null) sslSocket.removeHandshakeCompletedListener(listener); }
        @Override public void startHandshake() throws IOException { requireSsl().startHandshake(); }
        @Override public void setUseClientMode(boolean mode) { if (sslSocket != null) sslSocket.setUseClientMode(mode); }
        @Override public boolean getUseClientMode() { return sslSocket == null || sslSocket.getUseClientMode(); }
        @Override public void setNeedClientAuth(boolean need) { if (sslSocket != null) sslSocket.setNeedClientAuth(need); }
        @Override public boolean getNeedClientAuth() { return sslSocket != null && sslSocket.getNeedClientAuth(); }
        @Override public void setWantClientAuth(boolean want) { if (sslSocket != null) sslSocket.setWantClientAuth(want); }
        @Override public boolean getWantClientAuth() { return sslSocket != null && sslSocket.getWantClientAuth(); }
        @Override public void setEnableSessionCreation(boolean flag) { if (sslSocket != null) sslSocket.setEnableSessionCreation(flag); }
        @Override public boolean getEnableSessionCreation() { return sslSocket == null || sslSocket.getEnableSessionCreation(); }
    }
}

