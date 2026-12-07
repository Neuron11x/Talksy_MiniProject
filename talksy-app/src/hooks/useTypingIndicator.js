import { useState, useEffect, useRef, useCallback } from 'react';

/**
 * Custom hook to manage real-time typing indicators (both sending and receiving).
 *
 * @param {Object} options
 * @param {number|string|null} options.conversationId - channelId or dmConversationId
 * @param {Function} options.subscribeTyping - (conversationId, callback) => unsubscribe
 * @param {Function} options.sendTyping - (conversationId, isTyping) => void
 * @param {number|string} options.currentUserId - ID of current user (to ignore self-events)
 * @param {number} [options.clientTimeoutMs=3500] - timeout to auto-clear stale typing events
 * @param {number} [options.throttleMs=2500] - minimum gap between outgoing typing: true sends
 */
export function useTypingIndicator({
  conversationId,
  subscribeTyping,
  sendTyping,
  currentUserId,
  clientTimeoutMs = 3500,
  throttleMs = 2500,
}) {
  const [typingUsers, setTypingUsers] = useState({}); // userId -> name
  const isTypingRef = useRef(false);
  const lastSentRef = useRef(0);
  const stopTimeoutRef = useRef(null);
  const userTimersRef = useRef(new Map()); // userId -> timerId

  // Clean up outgoing and incoming on conversation change or unmount
  useEffect(() => {
    const timers = userTimersRef.current;
    let stopTimer = stopTimeoutRef.current;

    if (!conversationId || typeof subscribeTyping !== 'function') {
      return () => {
        timers.forEach((t) => clearTimeout(t));
        timers.clear();
        if (stopTimer) clearTimeout(stopTimer);
      };
    }

    const unsub = subscribeTyping(conversationId, (event) => {
      if (!event || !event.userId) return;
      if (String(event.userId) === String(currentUserId)) return; // Never show self

      const uid = String(event.userId);
      const name = event.displayName || event.fullName || 'Someone';

      if (event.typing) {
        // Clear existing timer if any
        if (timers.has(uid)) {
          clearTimeout(timers.get(uid));
        }

        const timerId = setTimeout(() => {
          timers.delete(uid);
          setTypingUsers((prev) => {
            const next = { ...prev };
            delete next[uid];
            return next;
          });
        }, clientTimeoutMs);

        timers.set(uid, timerId);
        setTypingUsers((prev) => ({
          ...prev,
          [uid]: name,
        }));
      } else {
        if (timers.has(uid)) {
          clearTimeout(timers.get(uid));
          timers.delete(uid);
        }
        setTypingUsers((prev) => {
          if (!prev[uid]) return prev;
          const next = { ...prev };
          delete next[uid];
          return next;
        });
      }
    });

    return () => {
      unsub();
      timers.forEach((t) => clearTimeout(t));
      timers.clear();
      if (stopTimeoutRef.current) {
        clearTimeout(stopTimeoutRef.current);
      }
      setTypingUsers({});
      isTypingRef.current = false;
      lastSentRef.current = 0;
    };
  }, [conversationId, subscribeTyping, currentUserId, clientTimeoutMs]);

  // Outgoing typing trigger (call on keystroke in composer textarea)
  const notifyTyping = useCallback(() => {
    if (!conversationId || typeof sendTyping !== 'function') return;

    const now = Date.now();
    if (!isTypingRef.current || now - lastSentRef.current > throttleMs) {
      sendTyping(conversationId, true);
      isTypingRef.current = true;
      lastSentRef.current = now;
    }

    if (stopTimeoutRef.current) {
      clearTimeout(stopTimeoutRef.current);
    }

    stopTimeoutRef.current = setTimeout(() => {
      if (isTypingRef.current) {
        sendTyping(conversationId, false);
        isTypingRef.current = false;
      }
    }, throttleMs);
  }, [conversationId, sendTyping, throttleMs]);

  // Outgoing stop typing trigger (call on send message or composer blur/clear)
  const stopTypingImmediately = useCallback(() => {
    if (stopTimeoutRef.current) {
      clearTimeout(stopTimeoutRef.current);
      stopTimeoutRef.current = null;
    }
    if (isTypingRef.current && conversationId && typeof sendTyping === 'function') {
      sendTyping(conversationId, false);
      isTypingRef.current = false;
    }
  }, [conversationId, sendTyping]);

  // Format typing label
  const names = Object.values(typingUsers);
  let typingLabel = '';
  if (names.length === 1) {
    typingLabel = `${names[0]} is typing...`;
  } else if (names.length === 2) {
    typingLabel = `${names[0]} and ${names[1]} are typing...`;
  } else if (names.length > 2) {
    typingLabel = `${names[0]}, ${names[1]}, and ${names.length - 2} others are typing...`;
  }

  return {
    isAnyoneTyping: names.length > 0,
    typingUsers: names,
    typingLabel,
    notifyTyping,
    stopTypingImmediately,
  };
}
