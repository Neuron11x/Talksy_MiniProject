import SockJS from 'sockjs-client';
import { Client } from '@stomp/stompjs';
import { getAccessToken, triggerRefreshToken, onAccessTokenChange } from './apiClient';

const BASE_URL = (import.meta.env.VITE_API_BASE_URL || 'http://localhost:8080').replace(/\/+$/, '');
const WS_ENDPOINT = `${BASE_URL}/ws`;

// Safe wrapper for SockJS constructor to handle ESM/CJS interop
function createSockJS() {
  const SockJSClass = SockJS.default || SockJS;
  return new SockJSClass(WS_ENDPOINT);
}

class RealtimeMessagingService {
  constructor() {
    this.client = null;
    this.status = 'DISCONNECTED'; // 'DISCONNECTED' | 'CONNECTING' | 'CONNECTED'
    this.statusListeners = new Set();
    this.channelSubscriptions = new Map(); // key `${workspaceId}:${channelId}` -> { subscription, callbacks: Set }
    this.dmSubscriptions = new Map(); // conversationId -> { subscription, callbacks: Set }
    this.anyDmListeners = new Set();
    this.presenceSubscriptions = new Map(); // workspaceId -> { subscription, callbacks: Set }
    this.channelTypingSubscriptions = new Map(); // `${workspaceId}:${channelId}` -> { subscription, callbacks: Set }
    this.dmTypingSubscriptions = new Map(); // conversationId -> { subscription, callbacks: Set }
    // Insight subscriptions
    this.channelInsightSubscriptions = new Map(); // `${workspaceId}:${channelId}` -> { subscription, callbacks: Set }
    this.dmInsightSubscriptions = new Map(); // conversationId -> { subscription, callbacks: Set }
    // Smart Action Suggestion & Notification subscriptions
    this.channelSuggestionSubscriptions = new Map(); // `${workspaceId}:${channelId}` -> { subscription, callbacks: Set }
    this.dmSuggestionSubscriptions = new Map(); // conversationId -> { subscription, callbacks: Set }
    this.notificationSubscription = { subscription: null, callbacks: new Set() };
    this.tokenUnsubscribe = null;
    this.isManualDisconnect = false;
  }

  /**
   * Subscribes a listener to connection lifecycle changes.
   * Immediately invokes the listener with the current status.
   */
  subscribeStatus(listener) {
    this.statusListeners.add(listener);
    try {
      listener(this.status);
    } catch {
      // quiet
    }
    return () => {
      this.statusListeners.delete(listener);
    };
  }

  setStatus(newStatus) {
    if (this.status === newStatus) return;
    this.status = newStatus;
    this.statusListeners.forEach((fn) => {
      try {
        fn(this.status);
      } catch {
        // quiet
      }
    });
  }

  getStatus() {
    return this.status;
  }

  isConnected() {
    return this.status === 'CONNECTED' && this.client?.connected;
  }

  /**
   * Connects to the STOMP broker if not already connected.
   */
  connect() {
    const token = getAccessToken();
    if (!token) {
      return;
    }

    if (this.client && (this.client.active || this.status === 'CONNECTED' || this.status === 'CONNECTING')) {
      return;
    }

    this.isManualDisconnect = false;
    this.setStatus('CONNECTING');

    // Listen to token renewal so active socket re-authenticates if needed
    if (!this.tokenUnsubscribe) {
      this.tokenUnsubscribe = onAccessTokenChange((newToken) => {
        if (!newToken) {
          this.disconnect();
        } else if (this.client) {
          this.client.connectHeaders = {
            Authorization: `Bearer ${newToken}`,
          };
          if (!this.client.connected && !this.isManualDisconnect) {
            this.client.activate();
          }
        }
      });
    }

    this.client = new Client({
      webSocketFactory: () => createSockJS(),
      reconnectDelay: 5000,
      heartbeatIncoming: 10000,
      heartbeatOutgoing: 10000,
      debug: () => {
        // Intentionally silent: never leak tokens or verbose payloads into browser console
      },
      beforeConnect: () => {
        const currentToken = getAccessToken();
        if (currentToken && this.client) {
          this.client.connectHeaders = {
            Authorization: `Bearer ${currentToken}`,
          };
        }
      },
      onConnect: () => {
        this.setStatus('CONNECTED');
        this.reestablishSubscriptions();
      },
      onDisconnect: () => {
        if (this.isManualDisconnect) {
          this.setStatus('DISCONNECTED');
        } else {
          this.setStatus('CONNECTING');
        }
      },
      onWebSocketClose: () => {
        if (this.isManualDisconnect) {
          this.setStatus('DISCONNECTED');
        } else {
          this.setStatus('CONNECTING');
        }
      },
      onStompError: async (frame) => {
        const errorMsg = frame.headers?.message || '';
        // If the error message indicates an expired token or auth failure, attempt token renewal
        if (errorMsg.toLowerCase().includes('expired') || errorMsg.toLowerCase().includes('reconnect')) {
          try {
            const newToken = await triggerRefreshToken();
            if (newToken && this.client) {
              this.client.connectHeaders = {
                Authorization: `Bearer ${newToken}`,
              };
              this.client.deactivate();
              setTimeout(() => {
                if (!this.isManualDisconnect) {
                  this.client.activate();
                }
              }, 500);
              return;
            }
          } catch {
            this.disconnect();
          }
        }
      },
    });

    this.client.activate();
  }

  /**
   * Gracefully disconnects the STOMP connection (e.g. on user logout).
   */
  disconnect() {
    this.isManualDisconnect = true;
    if (this.tokenUnsubscribe) {
      this.tokenUnsubscribe();
      this.tokenUnsubscribe = null;
    }
    if (this.client) {
      try {
        this.client.deactivate();
      } catch {
        // ignore
      }
      this.client = null;
    }
    this.channelSubscriptions.clear();
    this.dmSubscriptions.clear();
    this.anyDmListeners.clear();
    this.presenceSubscriptions.clear();
    this.channelTypingSubscriptions.clear();
    this.dmTypingSubscriptions.clear();
    this.channelInsightSubscriptions.clear();
    this.dmInsightSubscriptions.clear();
    this.channelSuggestionSubscriptions.clear();
    this.dmSuggestionSubscriptions.clear();
    if (this.notificationSubscription.subscription) {
      try { this.notificationSubscription.subscription.unsubscribe(); } catch { /* quiet */ }
    }
    this.notificationSubscription = { subscription: null, callbacks: new Set() };
    this.setStatus('DISCONNECTED');
  }

  /**
   * Re-establishes broker subscriptions after a reconnection.
   */
  reestablishSubscriptions() {
    if (!this.isConnected()) return;

    // Workspace presence
    this.presenceSubscriptions.forEach((subObj, workspaceId) => {
      this.subscribePresenceInternal(workspaceId, subObj);
    });

    // Channels
    this.channelSubscriptions.forEach((subObj, channelKey) => {
      const [workspaceId, channelId] = channelKey.split(':');
      this.subscribeChannelInternal(workspaceId, channelId, subObj);
    });

    // Channel typing
    this.channelTypingSubscriptions.forEach((subObj, channelKey) => {
      const [workspaceId, channelId] = channelKey.split(':');
      this.subscribeChannelTypingInternal(workspaceId, channelId, subObj);
    });

    // Direct Messages
    this.dmSubscriptions.forEach((subObj, conversationId) => {
      this.subscribeDmInternal(conversationId, subObj);
    });

    // Direct typing
    this.dmTypingSubscriptions.forEach((subObj, conversationId) => {
      this.subscribeDirectTypingInternal(conversationId, subObj);
    });

    // Channel insights
    this.channelInsightSubscriptions.forEach((subObj, channelKey) => {
      const [workspaceId, channelId] = channelKey.split(':');
      this.subscribeChannelInsightsInternal(workspaceId, channelId, subObj);
    });

    // DM insights
    this.dmInsightSubscriptions.forEach((subObj, conversationId) => {
      this.subscribeDmInsightsInternal(conversationId, subObj);
    });

    // Channel action suggestions
    this.channelSuggestionSubscriptions.forEach((subObj, channelKey) => {
      const [workspaceId, channelId] = channelKey.split(':');
      this.subscribeChannelActionSuggestionsInternal(workspaceId, channelId, subObj);
    });

    // DM action suggestions
    this.dmSuggestionSubscriptions.forEach((subObj, conversationId) => {
      this.subscribeDmActionSuggestionsInternal(conversationId, subObj);
    });

    // Personal notifications
    if (this.notificationSubscription.callbacks.size > 0) {
      this.subscribeNotificationsInternal();
    }
  }

  // ─── Channel messaging ─────────────────────────────────────────────────────

  /**
   * Subscribes to real-time messages for a channel.
   * Destination: /topic/workspaces/{workspaceId}/channels/{channelId}/messages
   * Returns an unsubscribe function.
   */
  subscribeToChannel(workspaceId, channelId, callback) {
    if (!workspaceId || !channelId || typeof callback !== 'function') {
      return () => { };
    }

    const key = `${workspaceId}:${channelId}`;
    let subObj = this.channelSubscriptions.get(key);

    if (!subObj) {
      subObj = {
        subscription: null,
        callbacks: new Set(),
      };
      this.channelSubscriptions.set(key, subObj);
      if (this.isConnected()) {
        this.subscribeChannelInternal(workspaceId, channelId, subObj);
      }
    }

    subObj.callbacks.add(callback);

    return () => {
      subObj.callbacks.delete(callback);
      if (subObj.callbacks.size === 0) {
        if (subObj.subscription) {
          try {
            subObj.subscription.unsubscribe();
          } catch {
            // quiet
          }
        }
        this.channelSubscriptions.delete(key);
      }
    };
  }

  subscribeChannelInternal(workspaceId, channelId, subObj) {
    if (!this.isConnected()) return;
    const destination = `/topic/workspaces/${workspaceId}/channels/${channelId}/messages`;
    try {
      if (subObj.subscription) {
        subObj.subscription.unsubscribe();
      }
      subObj.subscription = this.client.subscribe(destination, (message) => {
        try {
          const payload = JSON.parse(message.body);
          subObj.callbacks.forEach((cb) => {
            try {
              cb(payload);
            } catch {
              // quiet
            }
          });
        } catch {
          // malformed payload ignored
        }
      });
    } catch {
      // quiet
    }
  }

  /**
   * Publishes a message to a channel via STOMP application destination.
   * Destination: /app/workspaces/{workspaceId}/channels/{channelId}/messages
   */
  async sendChannelMessage(workspaceId, channelId, content, attachmentData) {
    if ((!content || !content.trim()) && !attachmentData) {
      throw new Error('Message content or attachment is required');
    }
    if (!workspaceId || !channelId) {
      throw new Error('Workspace ID and Channel ID are required');
    }
    if (!this.isConnected()) {
      throw new Error('Real-time connection is currently unavailable');
    }

    const destination = `/app/workspaces/${workspaceId}/channels/${channelId}/messages`;
    const payload = {
      content: content ? content.trim() : (attachmentData?.attachmentName || ''),
      ...(attachmentData || {}),
    };
    this.client.publish({
      destination,
      body: JSON.stringify(payload),
    });
  }

  // ─── Direct messaging ──────────────────────────────────────────────────────

  /**
   * Subscribes to direct messages for a specific conversation.
   * Destination: /user/queue/dm/{conversationId}
   * Returns an unsubscribe function.
   */
  subscribeToDirectMessage(conversationId, callback) {
    if (!conversationId || typeof callback !== 'function') {
      return () => { };
    }

    const convIdStr = String(conversationId);
    let subObj = this.dmSubscriptions.get(convIdStr);

    if (!subObj) {
      subObj = {
        subscription: null,
        callbacks: new Set(),
      };
      this.dmSubscriptions.set(convIdStr, subObj);
      if (this.isConnected()) {
        this.subscribeDmInternal(convIdStr, subObj);
      }
    }

    subObj.callbacks.add(callback);

    return () => {
      subObj.callbacks.delete(callback);
      if (subObj.callbacks.size === 0) {
        if (subObj.subscription) {
          try {
            subObj.subscription.unsubscribe();
          } catch {
            // quiet
          }
        }
        this.dmSubscriptions.delete(convIdStr);
      }
    };
  }

  /**
   * Registers a listener for direct messages across any conversation.
   * Used by Sidebar and DMPage conversation lists to update previews and unread badges.
   */
  onAnyDirectMessage(callback) {
    if (typeof callback !== 'function') return () => { };
    this.anyDmListeners.add(callback);
    return () => {
      this.anyDmListeners.delete(callback);
    };
  }

  subscribeDmInternal(conversationId, subObj) {
    if (!this.isConnected()) return;
    const destination = `/user/queue/dm/${conversationId}`;
    try {
      if (subObj.subscription) {
        subObj.subscription.unsubscribe();
      }
      subObj.subscription = this.client.subscribe(destination, (message) => {
        try {
          const payload = JSON.parse(message.body);
          // Notify conversation-specific listeners
          subObj.callbacks.forEach((cb) => {
            try {
              cb(payload);
            } catch {
              // quiet
            }
          });
          // Notify global DM listeners (for sidebar badge/previews)
          this.anyDmListeners.forEach((cb) => {
            try {
              cb(payload, Number(conversationId));
            } catch {
              // quiet
            }
          });
        } catch {
          // malformed payload ignored
        }
      });
    } catch {
      // quiet
    }
  }

  /**
   * Publishes a direct message via STOMP application destination.
   * Destination: /app/dm/conversations/{conversationId}/messages
   */
  async sendDirectMessage(conversationId, content, attachmentData) {
    if ((!content || !content.trim()) && !attachmentData) {
      throw new Error('Message content or attachment is required');
    }
    if (!conversationId) {
      throw new Error('Conversation ID is required');
    }
    if (!this.isConnected()) {
      throw new Error('Real-time connection is currently unavailable');
    }

    const destination = `/app/dm/conversations/${conversationId}/messages`;
    const payload = {
      content: content ? content.trim() : (attachmentData?.attachmentName || ''),
      ...(attachmentData || {}),
    };
    this.client.publish({
      destination,
      body: JSON.stringify(payload),
    });
  }

  // ─── Workspace Presence ────────────────────────────────────────────────────

  /**
   * Subscribes to real-time presence events for a workspace.
   * Destination: /topic/workspaces/{workspaceId}/presence
   * Returns an unsubscribe function.
   */
  subscribeToPresence(workspaceId, callback) {
    if (!workspaceId || typeof callback !== 'function') {
      return () => { };
    }

    const wsKey = String(workspaceId);
    let subObj = this.presenceSubscriptions.get(wsKey);

    if (!subObj) {
      subObj = {
        subscription: null,
        callbacks: new Set(),
      };
      this.presenceSubscriptions.set(wsKey, subObj);
      if (this.isConnected()) {
        this.subscribePresenceInternal(wsKey, subObj);
      }
    }

    subObj.callbacks.add(callback);

    return () => {
      subObj.callbacks.delete(callback);
      if (subObj.callbacks.size === 0) {
        if (subObj.subscription) {
          try {
            subObj.subscription.unsubscribe();
          } catch {
            // quiet
          }
        }
        this.presenceSubscriptions.delete(wsKey);
      }
    };
  }

  subscribePresenceInternal(workspaceId, subObj) {
    if (!this.isConnected()) return;
    const destination = `/topic/workspaces/${workspaceId}/presence`;
    try {
      if (subObj.subscription) {
        subObj.subscription.unsubscribe();
      }
      subObj.subscription = this.client.subscribe(destination, (message) => {
        try {
          const payload = JSON.parse(message.body);
          subObj.callbacks.forEach((cb) => {
            try {
              cb(payload);
            } catch {
              // quiet
            }
          });
        } catch {
          // ignore malformed
        }
      });
    } catch {
      // quiet
    }
  }

  // ─── Channel Typing ────────────────────────────────────────────────────────

  /**
   * Subscribes to typing indicator events for a channel.
   * Destination: /topic/workspaces/{workspaceId}/channels/{channelId}/typing
   * Returns an unsubscribe function.
   */
  subscribeToChannelTyping(workspaceId, channelId, callback) {
    if (!workspaceId || !channelId || typeof callback !== 'function') {
      return () => { };
    }

    const key = `${workspaceId}:${channelId}`;
    let subObj = this.channelTypingSubscriptions.get(key);

    if (!subObj) {
      subObj = {
        subscription: null,
        callbacks: new Set(),
      };
      this.channelTypingSubscriptions.set(key, subObj);
      if (this.isConnected()) {
        this.subscribeChannelTypingInternal(workspaceId, channelId, subObj);
      }
    }

    subObj.callbacks.add(callback);

    return () => {
      subObj.callbacks.delete(callback);
      if (subObj.callbacks.size === 0) {
        if (subObj.subscription) {
          try {
            subObj.subscription.unsubscribe();
          } catch {
            // quiet
          }
        }
        this.channelTypingSubscriptions.delete(key);
      }
    };
  }

  subscribeChannelTypingInternal(workspaceId, channelId, subObj) {
    if (!this.isConnected()) return;
    const destination = `/topic/workspaces/${workspaceId}/channels/${channelId}/typing`;
    try {
      if (subObj.subscription) {
        subObj.subscription.unsubscribe();
      }
      subObj.subscription = this.client.subscribe(destination, (message) => {
        try {
          const payload = JSON.parse(message.body);
          subObj.callbacks.forEach((cb) => {
            try {
              cb(payload);
            } catch {
              // quiet
            }
          });
        } catch {
          // quiet
        }
      });
    } catch {
      // quiet
    }
  }

  /**
   * Publishes typing status for a channel.
   * Destination: /app/workspaces/{workspaceId}/channels/{channelId}/typing
   */
  sendChannelTyping(workspaceId, channelId, isTyping) {
    if (!workspaceId || !channelId || !this.isConnected()) return;
    const destination = `/app/workspaces/${workspaceId}/channels/${channelId}/typing`;
    try {
      this.client.publish({
        destination,
        body: JSON.stringify({ typing: Boolean(isTyping) }),
      });
    } catch {
      // quiet
    }
  }

  // ─── Direct Message Typing ─────────────────────────────────────────────────

  /**
   * Subscribes to typing indicator events for a direct conversation.
   * Destination: /user/queue/dm/{conversationId}/typing
   * Returns an unsubscribe function.
   */
  subscribeToDirectTyping(conversationId, callback) {
    if (!conversationId || typeof callback !== 'function') {
      return () => { };
    }

    const convIdStr = String(conversationId);
    let subObj = this.dmTypingSubscriptions.get(convIdStr);

    if (!subObj) {
      subObj = {
        subscription: null,
        callbacks: new Set(),
      };
      this.dmTypingSubscriptions.set(convIdStr, subObj);
      if (this.isConnected()) {
        this.subscribeDirectTypingInternal(convIdStr, subObj);
      }
    }

    subObj.callbacks.add(callback);

    return () => {
      subObj.callbacks.delete(callback);
      if (subObj.callbacks.size === 0) {
        if (subObj.subscription) {
          try {
            subObj.subscription.unsubscribe();
          } catch {
            // quiet
          }
        }
        this.dmTypingSubscriptions.delete(convIdStr);
      }
    };
  }

  subscribeDirectTypingInternal(conversationId, subObj) {
    if (!this.isConnected()) return;
    const destination = `/user/queue/dm/${conversationId}/typing`;
    try {
      if (subObj.subscription) {
        subObj.subscription.unsubscribe();
      }
      subObj.subscription = this.client.subscribe(destination, (message) => {
        try {
          const payload = JSON.parse(message.body);
          subObj.callbacks.forEach((cb) => {
            try {
              cb(payload);
            } catch {
              // quiet
            }
          });
        } catch {
          // quiet
        }
      });
    } catch {
      // quiet
    }
  }

  /**
   * Publishes typing status for a direct conversation.
   * Destination: /app/dm/conversations/{conversationId}/typing
   */
  sendDirectTyping(conversationId, isTyping) {
    if (!conversationId || !this.isConnected()) return;
    const destination = `/app/dm/conversations/${conversationId}/typing`;
    try {
      this.client.publish({
        destination,
        body: JSON.stringify({ typing: Boolean(isTyping) }),
      });
    } catch {
      // quiet
    }
  }

  // ─── Conversation Intelligence (real-time insight push) ────────────────────

  /**
   * Subscribes to live insight events for a channel.
   * Destination: /topic/workspaces/{workspaceId}/channels/{channelId}/insights
   * Returns an unsubscribe function.
   */
  subscribeToChannelInsights(workspaceId, channelId, callback) {
    if (!workspaceId || !channelId || typeof callback !== 'function') return () => { };
    const key = `${workspaceId}:${channelId}`;
    let subObj = this.channelInsightSubscriptions.get(key);
    if (!subObj) {
      subObj = { subscription: null, callbacks: new Set() };
      this.channelInsightSubscriptions.set(key, subObj);
      if (this.isConnected()) {
        this.subscribeChannelInsightsInternal(workspaceId, channelId, subObj);
      }
    }
    subObj.callbacks.add(callback);
    return () => {
      subObj.callbacks.delete(callback);
      if (subObj.callbacks.size === 0) {
        if (subObj.subscription) {
          try { subObj.subscription.unsubscribe(); } catch { /* quiet */ }
        }
        this.channelInsightSubscriptions.delete(key);
      }
    };
  }

  subscribeChannelInsightsInternal(workspaceId, channelId, subObj) {
    if (!this.isConnected()) return;
    const destination = `/topic/workspaces/${workspaceId}/channels/${channelId}/insights`;
    try {
      if (subObj.subscription) subObj.subscription.unsubscribe();
      subObj.subscription = this.client.subscribe(destination, (message) => {
        try {
          const payload = JSON.parse(message.body);
          subObj.callbacks.forEach((cb) => { try { cb(payload); } catch { /* quiet */ } });
        } catch { /* malformed */ }
      });
    } catch { /* quiet */ }
  }

  /**
   * Subscribes to live insight events for a direct conversation.
   * Destination: /user/queue/dm/{conversationId}/insights
   * Returns an unsubscribe function.
   */
  subscribeToDirectMessageInsights(conversationId, callback) {
    if (!conversationId || typeof callback !== 'function') return () => { };
    const convIdStr = String(conversationId);
    let subObj = this.dmInsightSubscriptions.get(convIdStr);
    if (!subObj) {
      subObj = { subscription: null, callbacks: new Set() };
      this.dmInsightSubscriptions.set(convIdStr, subObj);
      if (this.isConnected()) {
        this.subscribeDmInsightsInternal(convIdStr, subObj);
      }
    }
    subObj.callbacks.add(callback);
    return () => {
      subObj.callbacks.delete(callback);
      if (subObj.callbacks.size === 0) {
        if (subObj.subscription) {
          try { subObj.subscription.unsubscribe(); } catch { /* quiet */ }
        }
        this.dmInsightSubscriptions.delete(convIdStr);
      }
    };
  }

  subscribeDmInsightsInternal(conversationId, subObj) {
    if (!this.isConnected()) return;
    // Secure per-user destination — Spring routes /user/queue/dm/{id}/insights
    // to the currently authenticated principal's session via convertAndSendToUser.
    const destination = `/user/queue/dm/${conversationId}/insights`;
    try {
      if (subObj.subscription) subObj.subscription.unsubscribe();
      subObj.subscription = this.client.subscribe(destination, (message) => {
        try {
          const payload = JSON.parse(message.body);
          subObj.callbacks.forEach((cb) => { try { cb(payload); } catch { /* quiet */ } });
        } catch { /* malformed */ }
      });
    } catch { /* quiet */ }
  }

  // ─── Smart Action Suggestions & Personal Notifications ───────────────────

  subscribeToChannelActionSuggestions(workspaceId, channelId, callback) {
    if (!workspaceId || !channelId || typeof callback !== 'function') return () => { };
    const key = `${workspaceId}:${channelId}`;
    let subObj = this.channelSuggestionSubscriptions.get(key);
    if (!subObj) {
      subObj = { subscription: null, callbacks: new Set() };
      this.channelSuggestionSubscriptions.set(key, subObj);
      if (this.isConnected()) {
        this.subscribeChannelActionSuggestionsInternal(workspaceId, channelId, subObj);
      }
    }
    subObj.callbacks.add(callback);
    return () => {
      subObj.callbacks.delete(callback);
      if (subObj.callbacks.size === 0) {
        if (subObj.subscription) {
          try { subObj.subscription.unsubscribe(); } catch { /* quiet */ }
        }
        this.channelSuggestionSubscriptions.delete(key);
      }
    };
  }

  subscribeChannelActionSuggestionsInternal(workspaceId, channelId, subObj) {
    if (!this.isConnected()) return;
    const destination = `/topic/workspaces/${workspaceId}/channels/${channelId}/action-suggestions`;
    try {
      if (subObj.subscription) subObj.subscription.unsubscribe();
      subObj.subscription = this.client.subscribe(destination, (message) => {
        try {
          const payload = JSON.parse(message.body);
          subObj.callbacks.forEach((cb) => { try { cb(payload); } catch { /* quiet */ } });
        } catch { /* malformed */ }
      });
    } catch { /* quiet */ }
  }

  subscribeToDmActionSuggestions(conversationId, callback) {
    if (!conversationId || typeof callback !== 'function') return () => { };
    const convIdStr = String(conversationId);
    let subObj = this.dmSuggestionSubscriptions.get(convIdStr);
    if (!subObj) {
      subObj = { subscription: null, callbacks: new Set() };
      this.dmSuggestionSubscriptions.set(convIdStr, subObj);
      if (this.isConnected()) {
        this.subscribeDmActionSuggestionsInternal(convIdStr, subObj);
      }
    }
    subObj.callbacks.add(callback);
    return () => {
      subObj.callbacks.delete(callback);
      if (subObj.callbacks.size === 0) {
        if (subObj.subscription) {
          try { subObj.subscription.unsubscribe(); } catch { /* quiet */ }
        }
        this.dmSuggestionSubscriptions.delete(convIdStr);
      }
    };
  }

  subscribeDmActionSuggestionsInternal(conversationId, subObj) {
    if (!this.isConnected()) return;
    const destination = `/user/queue/dm/${conversationId}/action-suggestions`;
    try {
      if (subObj.subscription) subObj.subscription.unsubscribe();
      subObj.subscription = this.client.subscribe(destination, (message) => {
        try {
          const payload = JSON.parse(message.body);
          subObj.callbacks.forEach((cb) => { try { cb(payload); } catch { /* quiet */ } });
        } catch { /* malformed */ }
      });
    } catch { /* quiet */ }
  }

  subscribeToNotifications(callback) {
    if (typeof callback !== 'function') return () => { };
    this.notificationSubscription.callbacks.add(callback);
    if (this.isConnected() && !this.notificationSubscription.subscription) {
      this.subscribeNotificationsInternal();
    }
    return () => {
      this.notificationSubscription.callbacks.delete(callback);
      if (this.notificationSubscription.callbacks.size === 0 && this.notificationSubscription.subscription) {
        try { this.notificationSubscription.subscription.unsubscribe(); } catch { /* quiet */ }
        this.notificationSubscription.subscription = null;
      }
    };
  }

  subscribeNotificationsInternal() {
    if (!this.isConnected()) return;
    const destination = '/user/queue/notifications';
    try {
      if (this.notificationSubscription.subscription) {
        this.notificationSubscription.subscription.unsubscribe();
      }
      this.notificationSubscription.subscription = this.client.subscribe(destination, (message) => {
        try {
          const payload = JSON.parse(message.body);
          this.notificationSubscription.callbacks.forEach((cb) => { try { cb(payload); } catch { /* quiet */ } });
        } catch { /* malformed */ }
      });
    } catch { /* quiet */ }
  }
}

export const realtimeService = new RealtimeMessagingService();

