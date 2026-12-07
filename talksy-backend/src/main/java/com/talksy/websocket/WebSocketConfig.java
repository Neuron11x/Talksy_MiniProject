package com.talksy.websocket;

import com.talksy.security.JwtService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.messaging.simp.config.ChannelRegistration;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.web.socket.config.annotation.EnableWebSocketMessageBroker;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;

/**
 * WebSocket/STOMP configuration for Talksy real-time messaging.
 *
 * <h3>Endpoint</h3>
 * {@code /ws} — SockJS fallback enabled so browser clients degrade gracefully.
 *
 * <h3>Broker destinations</h3>
 * <ul>
 *   <li>{@code /topic/workspaces/{workspaceId}/channels/{channelId}/messages} — broadcast to all
 *       subscribers of a channel (public-within-workspace only after subscription auth)</li>
 *   <li>{@code /user/queue/dm/{conversationId}} — user-specific queue for direct messages;
 *       Spring converts this to {@code /user/{principalName}/queue/dm/{conversationId}}</li>
 * </ul>
 *
 * <h3>Application destinations (client → server sends)</h3>
 * <ul>
 *   <li>{@code /app/workspaces/{workspaceId}/channels/{channelId}/messages}</li>
 *   <li>{@code /app/dm/conversations/{conversationId}/messages}</li>
 * </ul>
 *
 * <h3>Token expiry and reconnect policy</h3>
 * Access tokens last 15 minutes. When the JWT supplied in the CONNECT frame expires, the
 * next SEND or SUBSCRIBE from the same session will be rejected by the inbound interceptor and
 * a STOMP ERROR frame is sent, causing the client to disconnect. The frontend must reconnect
 * and supply a freshly refreshed access token. This makes the 15-minute access window a natural
 * WebSocket session boundary; no token-refresh plumbing is done inside the WebSocket layer.
 *
 * <h3>Scaling note</h3>
 * The simple in-memory broker is used here. For multi-instance deployments a full broker relay
 * (e.g. RabbitMQ or ActiveMQ with STOMP plugin) must replace it.
 */
@Configuration
@EnableWebSocketMessageBroker
public class WebSocketConfig implements WebSocketMessageBrokerConfigurer {

    private final String allowedOrigins;
    private final StompAuthChannelInterceptor stompAuthChannelInterceptor;

    public WebSocketConfig(
            @Value("${talksy.cors.allowed-origins:http://localhost:5173}") String allowedOrigins,
            StompAuthChannelInterceptor stompAuthChannelInterceptor) {
        this.allowedOrigins = allowedOrigins;
        this.stompAuthChannelInterceptor = stompAuthChannelInterceptor;
    }

    @Override
    public void registerStompEndpoints(StompEndpointRegistry registry) {
        // Build the list of allowed origins from the same config property used for HTTP CORS.
        // Wildcard origins are explicitly rejected — credentialed WebSocket connections must
        // only be accepted from declared trusted origins.
        String[] origins = parseOrigins(allowedOrigins);

        registry.addEndpoint("/ws")
                .setAllowedOrigins(origins)   // explicit list; never "*"
                .withSockJS();                 // SockJS fallback for older browsers / proxies
    }

    @Override
    public void configureMessageBroker(MessageBrokerRegistry registry) {
        // Client-to-server sends must be prefixed with /app
        registry.setApplicationDestinationPrefixes("/app");

        // Enable the simple in-memory broker for /topic (broadcast) and /queue (user queues)
        registry.enableSimpleBroker("/topic", "/queue");

        // Spring's convertAndSendToUser will route /user/queue/... destinations
        registry.setUserDestinationPrefix("/user");
    }

    @Override
    public void configureClientInboundChannel(ChannelRegistration registration) {
        // The interceptor authenticates CONNECT frames and authorizes SUBSCRIBE / SEND frames.
        registration.interceptors(stompAuthChannelInterceptor);
    }

    // ─── private helpers ──────────────────────────────────────────────────────

    private String[] parseOrigins(String csv) {
        if (csv == null || csv.isBlank()) {
            return new String[]{"http://localhost:5173"};
        }
        String[] parts = csv.split(",");
        String[] trimmed = new String[parts.length];
        for (int i = 0; i < parts.length; i++) {
            trimmed[i] = parts[i].trim();
        }
        return trimmed;
    }
}
