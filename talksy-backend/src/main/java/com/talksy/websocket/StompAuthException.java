package com.talksy.websocket;

/**
 * Thrown by {@link StompAuthChannelInterceptor} when a STOMP frame is rejected due to
 * authentication or authorization failure.
 *
 * Spring's STOMP support catches {@link RuntimeException} from channel interceptors and
 * converts them into a STOMP ERROR frame for the client, then disconnects the session.
 * The message is included in the ERROR frame's message header.
 *
 * We extend {@code RuntimeException} directly so that Spring's messaging infrastructure
 * propagates it naturally.  We intentionally do NOT include stack traces in the message
 * to avoid leaking internal details to the client.
 */
public class StompAuthException extends RuntimeException {

    public StompAuthException(String message) {
        // Stack trace is suppressed — not useful for client-visible auth errors and
        // prevents accidental credential leakage in serialised exception messages.
        super(message, null, true, false);
    }
}
