import { createContext, useState, useEffect, useMemo, useCallback } from 'react';
import { useAuth } from '../hooks/useAuth';
import { realtimeService } from '../services/realtimeMessaging';
import { getWorkspacePresence } from '../services/workspaceService';

// eslint-disable-next-line react/only-export-components
export const RealtimeContext = createContext(null);

export function RealtimeProvider({ children }) {
  const { isAuthenticated, token, user } = useAuth();
  const [status, setStatus] = useState(() => realtimeService.getStatus());
  const [presenceMap, setPresenceMap] = useState({});

  const workspaceId = user?.workspace?.id;

  // Listen to connection status changes
  useEffect(() => {
    const unsub = realtimeService.subscribeStatus((newStatus) => {
      setStatus(newStatus);
    });
    return unsub;
  }, []);

  // Connect when authenticated and disconnect on logout
  useEffect(() => {
    if (isAuthenticated && token) {
      realtimeService.connect();
    } else {
      realtimeService.disconnect();
    }
  }, [isAuthenticated, token]);

  // Manage workspace presence subscription and initial snapshot
  useEffect(() => {
    let isSubscribed = true;

    if (!isAuthenticated || !workspaceId || status !== 'CONNECTED') {
      return;
    }

    // 1. Fetch initial snapshot from REST endpoint
    getWorkspacePresence(workspaceId)
      .then((presenceList) => {
        if (!isSubscribed || !Array.isArray(presenceList)) return;
        setPresenceMap((prev) => {
          const updated = { ...prev };
          presenceList.forEach((member) => {
            if (member.userId) {
              updated[member.userId] = member.status;
            }
          });
          return updated;
        });
      })
      .catch(() => {
        // Quietly handle network / permission errors without breaking the UI
      });

    // 2. Subscribe to live presence changes via STOMP broker
    const unsubscribePresence = realtimeService.subscribeToPresence(workspaceId, (event) => {
      if (!isSubscribed || !event?.userId) return;
      setPresenceMap((prev) => ({
        ...prev,
        [event.userId]: event.status,
      }));
    });

    return () => {
      isSubscribed = false;
      unsubscribePresence();
      setPresenceMap({});
    };
  }, [isAuthenticated, workspaceId, status]);

  const isUserOnline = useCallback(
    (userId) => {
      if (!userId) return false;
      return presenceMap[userId] === 'ONLINE';
    },
    [presenceMap]
  );

  const value = useMemo(
    () => ({
      status,
      isConnected: status === 'CONNECTED',
      presenceMap,
      isUserOnline,
      subscribeToPresence: (wsId, callback) =>
        realtimeService.subscribeToPresence(wsId, callback),
      subscribeToChannel: (wsId, channelId, callback) =>
        realtimeService.subscribeToChannel(wsId, channelId, callback),
      sendChannelMessage: (wsId, channelId, content, attachmentData) =>
        realtimeService.sendChannelMessage(wsId, channelId, content, attachmentData),
      subscribeToChannelTyping: (wsId, channelId, callback) =>
        realtimeService.subscribeToChannelTyping(wsId, channelId, callback),
      sendChannelTyping: (wsId, channelId, isTyping) =>
        realtimeService.sendChannelTyping(wsId, channelId, isTyping),
      subscribeToDirectMessage: (conversationId, callback) =>
        realtimeService.subscribeToDirectMessage(conversationId, callback),
      sendDirectMessage: (conversationId, content, attachmentData) =>
        realtimeService.sendDirectMessage(conversationId, content, attachmentData),
      subscribeToDirectTyping: (conversationId, callback) =>
        realtimeService.subscribeToDirectTyping(conversationId, callback),
      sendDirectTyping: (conversationId, isTyping) =>
        realtimeService.sendDirectTyping(conversationId, isTyping),
      onAnyDirectMessage: (callback) =>
        realtimeService.onAnyDirectMessage(callback),
      registerConversations: (conversationIds) => {
        if (!Array.isArray(conversationIds)) return () => { };
        const unsubs = conversationIds.map((id) =>
          realtimeService.subscribeToDirectMessage(id, () => { })
        );
        return () => {
          unsubs.forEach((unsub) => unsub());
        };
      },
      subscribeToChannelInsights: (wsId, channelId, callback) =>
        realtimeService.subscribeToChannelInsights(wsId, channelId, callback),
      subscribeToDirectMessageInsights: (conversationId, callback) =>
        realtimeService.subscribeToDirectMessageInsights(conversationId, callback),
      subscribeToChannelActionSuggestions: (wsId, channelId, callback) =>
        realtimeService.subscribeToChannelActionSuggestions(wsId, channelId, callback),
      subscribeToDmActionSuggestions: (conversationId, callback) =>
        realtimeService.subscribeToDmActionSuggestions(conversationId, callback),
      subscribeToNotifications: (callback) =>
        realtimeService.subscribeToNotifications(callback),
    }),
    [status, presenceMap, isUserOnline]
  );

  return <RealtimeContext.Provider value={value}>{children}</RealtimeContext.Provider>;
}
