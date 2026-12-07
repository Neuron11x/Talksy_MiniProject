import { useState, useEffect, useCallback } from 'react';
import { actionSuggestionService } from '../services/actionSuggestionService';
import { useRealtime } from './useRealtime';

/**
 * Shared hook managing Smart Action Extraction suggestions for either
 * a Channel (workspaceId + channelId) or a Direct Conversation (conversationId).
 */
export function useConversationActionSuggestions({ mode, workspaceId, channelId, conversationId }) {
  const [suggestions, setSuggestions] = useState([]);
  const [loading, setLoading] = useState(false);
  const [inFlightIds, setInFlightIds] = useState(() => new Set());
  const [errorsById, setErrorsById] = useState({});
  const { subscribeToChannelActionSuggestions, subscribeToDmActionSuggestions } = useRealtime();

  const scopeValid = mode === 'channel'
    ? Boolean(workspaceId && channelId)
    : mode === 'dm'
      ? Boolean(conversationId)
      : false;

  const reload = useCallback(async () => {
    if (!scopeValid) {
      setSuggestions([]);
      return;
    }
    setLoading(true);
    try {
      const data = mode === 'channel'
        ? await actionSuggestionService.getChannelSuggestions(workspaceId, channelId)
        : await actionSuggestionService.getDmSuggestions(conversationId);
      setSuggestions(Array.isArray(data) ? data : []);
    } catch {
      setSuggestions([]);
    } finally {
      setLoading(false);
    }
  }, [mode, workspaceId, channelId, conversationId, scopeValid]);

  useEffect(() => {
    let active = true;
    const req = !scopeValid
      ? Promise.resolve([])
      : mode === 'channel'
        ? actionSuggestionService.getChannelSuggestions(workspaceId, channelId)
        : actionSuggestionService.getDmSuggestions(conversationId);

    req
      .then((data) => {
        if (!active) return;
        setSuggestions(Array.isArray(data) ? data : []);
        setErrorsById({});
        setInFlightIds(new Set());
      })
      .catch(() => {
        if (!active) return;
        setSuggestions([]);
      })
      .finally(() => {
        if (active) setLoading(false);
      });

    return () => { active = false; };
  }, [mode, workspaceId, channelId, conversationId, scopeValid]);

  useEffect(() => {
    if (!scopeValid) return undefined;

    const handleRealtimeEvent = (event) => {
      const incoming = event?.suggestion || event;
      if (!incoming?.id) {
        reload();
        return;
      }
      if (event?.eventType === 'REJECTED' || incoming.lifecycleStatus === 'REJECTED') {
        setSuggestions((prev) => prev.filter((item) => item.id !== incoming.id));
        return;
      }
      setSuggestions((prev) => {
        const exists = prev.some((item) => item.id === incoming.id);
        if (exists) {
          return prev.map((item) => (item.id === incoming.id ? incoming : item));
        }
        return [incoming, ...prev];
      });
    };

    if (mode === 'channel') {
      return subscribeToChannelActionSuggestions(workspaceId, channelId, handleRealtimeEvent);
    }
    return subscribeToDmActionSuggestions(conversationId, handleRealtimeEvent);
  }, [
    mode,
    scopeValid,
    workspaceId,
    channelId,
    conversationId,
    subscribeToChannelActionSuggestions,
    subscribeToDmActionSuggestions,
    reload,
  ]);

  const runAction = useCallback(async (suggestionId, fn) => {
    setInFlightIds((prev) => new Set(prev).add(suggestionId));
    setErrorsById((prev) => ({ ...prev, [suggestionId]: null }));
    try {
      return await fn();
    } catch (err) {
      setErrorsById((prev) => ({
        ...prev,
        [suggestionId]: err?.message || 'Action failed. Please refresh and try again.',
      }));
      if (err?.status === 409) {
        reload();
      }
      throw err;
    } finally {
      setInFlightIds((prev) => {
        const next = new Set(prev);
        next.delete(suggestionId);
        return next;
      });
    }
  }, [reload]);

  const updateSuggestion = useCallback(async (suggestionId, payload) => {
    const updated = await runAction(suggestionId, () =>
      actionSuggestionService.updateSuggestion(suggestionId, payload)
    );
    if (updated?.id) {
      setSuggestions((prev) => prev.map((item) => (item.id === updated.id ? updated : item)));
    }
    return updated;
  }, [runAction]);

  const acceptSuggestion = useCallback(async (suggestionId, payload = null) => {
    const accepted = await runAction(suggestionId, () =>
      actionSuggestionService.acceptSuggestion(suggestionId, payload)
    );
    if (accepted?.id) {
      setSuggestions((prev) => prev.map((item) => (item.id === accepted.id ? accepted : item)));
    }
    return accepted;
  }, [runAction]);

  const rejectSuggestion = useCallback(async (suggestionId, globalReject = false) => {
    await runAction(suggestionId, () =>
      actionSuggestionService.rejectSuggestion(suggestionId, globalReject)
    );
    setSuggestions((prev) => prev.filter((item) => item.id !== suggestionId));
  }, [runAction]);

  return {
    suggestions,
    loading,
    inFlightIds,
    errorsById,
    reload,
    updateSuggestion,
    acceptSuggestion,
    rejectSuggestion,
  };
}
