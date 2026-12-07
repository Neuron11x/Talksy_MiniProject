import { Fragment, useState, useRef, useEffect, useCallback, useMemo } from 'react';
import { useLocation, useNavigate } from 'react-router-dom';
import Sidebar from '../components/Sidebar';
import ConnectionStatusBadge from '../components/ConnectionStatusBadge';
import ActionSuggestionCard from '../components/ActionSuggestionCard';
import ConversationSummaryPanel from '../components/ConversationSummaryPanel';
import { useAuth } from '../hooks/useAuth';
import { useRealtime } from '../hooks/useRealtime';
import { useTypingIndicator } from '../hooks/useTypingIndicator';
import { useConversationActionSuggestions } from '../hooks/useConversationActionSuggestions';
import { directMessageService } from '../services/directMessageService';
import { insightService } from '../services/insightService';
import { formatTime } from '../utils/chatUtils';
import { groupSuggestionsByAnchor, jumpToConversationMessage } from '../utils/suggestionAnchor';
import { apiRequest } from '../services/apiClient';

const BASE_URL = (import.meta.env.VITE_API_BASE_URL || 'http://localhost:8080').replace(/\/+$/, '');

const EMOJI_LIST = ['😀', '😂', '😍', '🥳', '😎', '🤔', '👍', '👏', '🙌', '❤️', '🔥', '✅', '⚡', '🚀', '💡', '📌', '⚠️', '🎉'];
function SimpleEmojiPicker({ onSelect, onClose }) {
  return (
    <div style={{ position: 'absolute', bottom: '100%', left: 0, background: 'var(--color-surface-container-lowest)', border: '1px solid var(--color-border)', borderRadius: '0.5rem', padding: '8px', display: 'flex', flexWrap: 'wrap', gap: '4px', width: '220px', boxShadow: '0 4px 16px rgba(0,0,0,0.2)', zIndex: 100 }}>
      {EMOJI_LIST.map(e => (
        <button key={e} onClick={() => { onSelect(e); onClose(); }} style={{ background: 'none', border: 'none', cursor: 'pointer', fontSize: '20px', padding: '2px', borderRadius: '4px', lineHeight: 1 }} title={e}>{e}</button>
      ))}
    </div>
  );
}

export default function DMPage() {
  const { user } = useAuth();
  const {
    subscribeToDirectMessage,
    sendDirectMessage,
    onAnyDirectMessage,
    registerConversations,
    isConnected,
    isUserOnline,
    subscribeToDirectTyping,
    sendDirectTyping,
    subscribeToDirectMessageInsights,
  } = useRealtime();
  const workspaceId = user?.workspace?.id;
  const location = useLocation();
  const navigate = useNavigate();

  const [conversations, setConversations] = useState([]);
  const [activeConversation, setActiveConversation] = useState(null);
  const [searchQuery, setSearchQuery] = useState('');
  const [loadingConversations, setLoadingConversations] = useState(true);
  const [conversationsError, setConversationsError] = useState(null);

  const [messages, setMessages] = useState([]);
  const [loadingMessages, setLoadingMessages] = useState(false);
  const [messagesError, setMessagesError] = useState(null);
  const [page, setPage] = useState(0);
  const [hasMore, setHasMore] = useState(false);
  const [loadingMore, setLoadingMore] = useState(false);

  const [inputText, setInputText] = useState('');
  const [isSending, setIsSending] = useState(false);
  const [sendError, setSendError] = useState(null);

  // Attachment + emoji state
  const [pendingAttachment, setPendingAttachment] = useState(null);
  const [attachmentUploading, setAttachmentUploading] = useState(false);
  const [attachmentError, setAttachmentError] = useState(null);
  const [showEmojiPicker, setShowEmojiPicker] = useState(false);
  const fileInputRef = useRef(null);
  const [showContext, setShowContext] = useState(true);

  // ── DM Insights state ──────────────────────────────────────────────────
  const [dmInsights, setDmInsights] = useState([]);
  const [dmInsightLoading, setDmInsightLoading] = useState(false);
  const [dmInsightTab, setDmInsightTab] = useState('insights'); // 'insights' | 'summary'
  const [dmSummaryData, setDmSummaryData] = useState(null);
  const [dmSummaryLoading, setDmSummaryLoading] = useState(false);
  const [dmSummaryError, setDmSummaryError] = useState(null);
  // reviewError: insightId → error string for inline display
  const [dmReviewError, setDmReviewError] = useState({});
  // inFlightReviews: prevents double-submit
  const [dmInFlight, setDmInFlight] = useState(() => new Set());
  // summaryStale: true when a new DM message arrived since last summary fetch
  const [dmSummaryStale, setDmSummaryStale] = useState(false);

  // New Conversation Modal
  const [showNewModal, setShowNewModal] = useState(() => {
    if (typeof window === 'undefined') return false;
    return new URLSearchParams(window.location.search).get('new') === 'true';
  });
  const [workspaceMembers, setWorkspaceMembers] = useState([]);
  const [loadingMembers, setLoadingMembers] = useState(false);
  const [selectedMemberId, setSelectedMemberId] = useState('');
  const [memberSearchQuery, setMemberSearchQuery] = useState('');
  const [modalError, setModalError] = useState(null);
  const [isStartingConv, setIsStartingConv] = useState(false);

  const streamRef = useRef(null);
  const markedReadRef = useRef(new Set());

  const {
    suggestions: dmSuggestions,
    inFlightIds: dmSuggestionInFlightIds,
    errorsById: dmSuggestionErrors,
    updateSuggestion: updateDmSuggestion,
    acceptSuggestion: acceptDmSuggestion,
    rejectSuggestion: rejectDmSuggestion,
  } = useConversationActionSuggestions({
    mode: 'dm',
    conversationId: activeConversation?.id,
  });

  const { byMessageId: dmSuggestionsByMsgId, unanchored: dmUnanchoredSuggestions } = useMemo(
    () => groupSuggestionsByAnchor(dmSuggestions, messages),
    [dmSuggestions, messages]
  );

  // Typing indicator hook for current DM conversation
  const {
    isAnyoneTyping,
    typingLabel,
    notifyTyping,
    stopTypingImmediately,
  } = useTypingIndicator({
    conversationId: activeConversation?.id,
    subscribeTyping: subscribeToDirectTyping,
    sendTyping: sendDirectTyping,
    currentUserId: user?.id,
  });

  // Helper to extract peer user from participants
  const getPeer = useCallback(
    (conv) => {
      if (!conv || !Array.isArray(conv.participants)) return null;
      return conv.participants.find((p) => p.id !== user?.id) || conv.participants[0] || null;
    },
    [user?.id]
  );

  useEffect(() => {
    let active = true;
    const params = new URLSearchParams(location.search);
    const convIdFromUrl = params.get('id');

    async function initConversations() {
      try {
        const data = await directMessageService.listConversations();
        if (!active) return;
        const list = Array.isArray(data) ? data : [];
        setConversations(list);

        if (list.length > 0) {
          const found = convIdFromUrl
            ? list.find((c) => String(c.id) === String(convIdFromUrl))
            : null;
          setActiveConversation(found || list[0]);
        } else {
          setActiveConversation(null);
        }
      } catch (err) {
        if (active) setConversationsError(err.message || 'Failed to load direct conversations');
      } finally {
        if (active) setLoadingConversations(false);
      }
    }

    initConversations();

    return () => {
      active = false;
    };
  }, [location.search]);

  // Load messages for the active conversation
  useEffect(() => {
    let active = true;
    if (!activeConversation?.id) {
      return;
    }

    async function initMessages() {
      try {
        const pageSize = 50;
        const data = await directMessageService.getMessages(activeConversation.id, 0, pageSize);
        if (!active) return;
        const list = Array.isArray(data) ? data : [];
        setMessages(list);
        setHasMore(list.length === pageSize);
        setPage(0);
      } catch (err) {
        if (active) setMessagesError(err.message || 'Failed to load messages');
      } finally {
        if (active) setLoadingMessages(false);
      }
    }

    initMessages();
    return () => {
      active = false;
    };
  }, [activeConversation?.id]);

  // Register all loaded conversations so incoming DMs trigger preview & unread updates
  useEffect(() => {
    if (conversations.length > 0) {
      const unsub = registerConversations(conversations.map((c) => c.id));
      return unsub;
    }
  }, [conversations, registerConversations]);

  // Real-time STOMP subscription for the active conversation
  useEffect(() => {
    if (!activeConversation?.id) return;
    const currentConvId = activeConversation.id;

    const unsub = subscribeToDirectMessage(currentConvId, (incoming) => {
      if (activeConversation?.id !== currentConvId) return;
      setMessages((prev) => {
        if (prev.some((m) => m.id === incoming.id)) return prev;
        return [...prev, incoming];
      });
      // Mark summary as stale — do NOT auto-regenerate
      setDmSummaryStale(true);
    });

    return () => {
      unsub();
    };
  }, [activeConversation?.id, subscribeToDirectMessage]);

  // Listen to any direct message to update conversation list previews and unread badges
  useEffect(() => {
    const unsub = onAnyDirectMessage((incoming, convId) => {
      setConversations((prev) =>
        prev.map((c) => {
          if (c.id === convId) {
            const isCurrentlyActive = activeConversation?.id === convId;
            const isIncomingFromPeer = incoming.sender?.id !== user?.id;
            const newUnread =
              !isCurrentlyActive && isIncomingFromPeer
                ? (c.unreadCount || 0) + 1
                : c.unreadCount;
            return {
              ...c,
              lastMessage: incoming,
              unreadCount: newUnread,
            };
          }
          return c;
        })
      );
    });
    return unsub;
  }, [onAnyDirectMessage, activeConversation?.id, user?.id]);

  // Reconcile missed messages when connection restores
  const prevConnectedRef = useRef(isConnected);
  useEffect(() => {
    if (!prevConnectedRef.current && isConnected && activeConversation?.id) {
      directMessageService
        .getMessages(activeConversation.id, 0, 50)
        .then((data) => {
          if (Array.isArray(data)) {
            setMessages((prev) => {
              const map = new Map();
              prev.forEach((m) => map.set(m.id, m));
              data.forEach((m) => map.set(m.id, m));
              return Array.from(map.values()).sort(
                (a, b) => new Date(a.createdAt || 0) - new Date(b.createdAt || 0)
              );
            });
          }
        })
        .catch(() => { });
    }
    prevConnectedRef.current = isConnected;
  }, [isConnected, activeConversation?.id]);

  // Clear DM insights immediately when no conversation is selected
  useEffect(() => {
    if (!activeConversation?.id) {
      setDmInsights([]);
      setDmSummaryData(null);
      setDmSummaryError(null);
      setDmInFlight(new Set());
    }
  }, [activeConversation?.id]);

  // Load DM insights from REST when active conversation changes
  useEffect(() => {
    if (!activeConversation?.id) return;
    let active = true;
    setDmInsightLoading(true);
    insightService.getDmInsights(activeConversation.id)
      .then((data) => { if (active) setDmInsights(Array.isArray(data) ? data : []); })
      .catch(() => { if (active) setDmInsights([]); })
      .finally(() => { if (active) setDmInsightLoading(false); });
    return () => { active = false; };
  }, [activeConversation?.id]);

  // STOMP: subscribe to live DM insight events for the active conversation
  // Events are treated as notifications only — we reconcile via REST to get full DTO.
  useEffect(() => {
    if (!activeConversation?.id) return;
    const capturedConvId = activeConversation.id;
    const unsub = subscribeToDirectMessageInsights(capturedConvId, (_event) => {
      // Guard against stale events from previously active conversations
      if (capturedConvId !== activeConversation?.id) return;
      insightService.getDmInsights(capturedConvId)
        .then((data) => {
          if (!Array.isArray(data)) return;
          setDmInsights((prev) => {
            // Deduplicate by insight ID: merge server list, preserving order
            const existingIds = new Set(prev.map((i) => i.id));
            const incoming = data.filter((i) => !existingIds.has(i.id));
            return incoming.length > 0 ? [...prev, ...incoming] : data;
          });
        })
        .catch(() => { });
    });
    return unsub;
  }, [activeConversation?.id, subscribeToDirectMessageInsights]);

  const INSIGHT_META = {
    TASK: { icon: 'task_alt', color: 'var(--color-primary)', label: 'Task' },
    DEADLINE: { icon: 'schedule', color: '#ef4444', label: 'Deadline' },
    MEETING: { icon: 'groups', color: '#8b5cf6', label: 'Meeting' },
    EVENT: { icon: 'event', color: '#f59e0b', label: 'Event' },
    DECISION: { icon: 'gavel', color: '#10b981', label: 'Decision' },
    SUMMARY: { icon: 'summarize', color: 'var(--color-tertiary)', label: 'Summary' },
  };

  const handleDmDismiss = async (insightId) => {
    if (dmInFlight.has(insightId)) return;
    setDmInFlight((prev) => new Set(prev).add(insightId));
    setDmReviewError((prev) => ({ ...prev, [insightId]: null }));
    try {
      await insightService.updateStatus(insightId, 'DISMISSED');
      // Reconcile from server — server state is authoritative
      const data = await insightService.getDmInsights(activeConversation.id);
      setDmInsights(Array.isArray(data) ? data : []);
    } catch (err) {
      setDmReviewError((prev) => ({ ...prev, [insightId]: err?.message || 'Failed to dismiss' }));
    } finally {
      setDmInFlight((prev) => {
        const next = new Set(prev);
        next.delete(insightId);
        return next;
      });
    }
  };

  const handleDmAccept = async (insightId) => {
    if (dmInFlight.has(insightId)) return;
    setDmInFlight((prev) => new Set(prev).add(insightId));
    setDmReviewError((prev) => ({ ...prev, [insightId]: null }));
    try {
      await insightService.updateStatus(insightId, 'ACCEPTED');
      // Reconcile from server — do NOT locally create tasks
      const data = await insightService.getDmInsights(activeConversation.id);
      setDmInsights(Array.isArray(data) ? data : []);
    } catch (err) {
      setDmReviewError((prev) => ({ ...prev, [insightId]: err?.message || 'Failed to accept' }));
    } finally {
      setDmInFlight((prev) => {
        const next = new Set(prev);
        next.delete(insightId);
        return next;
      });
    }
  };

  const handleDmSummary = async () => {
    if (!activeConversation?.id) return;
    setDmSummaryLoading(true);
    setDmSummaryError(null);
    try {
      const data = await insightService.generateDmConversationSummary(activeConversation.id);
      setDmSummaryData(data || null);
      setDmSummaryStale(false);
    } catch (err) {
      setDmSummaryError(err.message || 'Failed to generate summary');
    } finally {
      setDmSummaryLoading(false);
    }
  };

  /**
   * Navigate to the source DM message.
   * Scrolls to the message element by ID within the current conversation.
   */
  const handleDmNavigateToSource = useCallback((insight) => {
    const srcId = insight.sourceDmMessageId;
    if (!srcId) return;
    const el = document.getElementById(`dm-msg-${srcId}`);
    if (el) {
      el.scrollIntoView({ behavior: 'smooth', block: 'center' });
      el.classList.add('msg-highlight');
      setTimeout(() => el.classList.remove('msg-highlight'), 2500);
    }
    // Note: cross-conversation DM source navigation is not implemented —
    // insights are scoped to the active conversation so srcId will always
    // belong to the currently open conversation.
  }, []);


  const loadMoreMessages = async () => {
    if (!activeConversation?.id || loadingMore || !hasMore) return;
    setLoadingMore(true);
    const nextPage = page + 1;
    try {
      const pageSize = 50;
      const data = await directMessageService.getMessages(activeConversation.id, nextPage, pageSize);
      const list = Array.isArray(data) ? data : [];
      setHasMore(list.length === pageSize);
      setPage(nextPage);

      const prevHeight = streamRef.current?.scrollHeight || 0;
      setMessages((prev) => [...list, ...prev]);
      setTimeout(() => {
        if (streamRef.current) {
          const newHeight = streamRef.current.scrollHeight;
          streamRef.current.scrollTop = newHeight - prevHeight;
        }
      }, 0);
    } catch (err) {
      setMessagesError(err.message || 'Failed to load earlier messages');
    } finally {
      setLoadingMore(false);
    }
  };

  const reloadConversations = useCallback(async () => {
    setLoadingConversations(true);
    setConversationsError(null);
    try {
      const data = await directMessageService.listConversations();
      const list = Array.isArray(data) ? data : [];
      setConversations(list);
      if (list.length > 0) {
        setActiveConversation((prev) => (prev && list.find((c) => c.id === prev.id)) || list[0]);
      } else {
        setActiveConversation(null);
      }
    } catch (err) {
      setConversationsError(err.message || 'Failed to load direct conversations');
    } finally {
      setLoadingConversations(false);
    }
  }, []);

  const reloadMessages = useCallback(async () => {
    if (!activeConversation?.id) return;
    setLoadingMessages(true);
    setMessagesError(null);
    try {
      const data = await directMessageService.getMessages(activeConversation.id, 0, 50);
      const list = Array.isArray(data) ? data : [];
      setMessages(list);
      setHasMore(list.length === 50);
      setPage(0);
    } catch (err) {
      setMessagesError(err.message || 'Failed to load messages');
    } finally {
      setLoadingMessages(false);
    }
  }, [activeConversation]);

  // Read receipts processing: mark unread incoming messages as read
  useEffect(() => {
    if (!activeConversation?.id || !user?.id || messages.length === 0) return;

    const unreadIncoming = messages.filter(
      (m) =>
        m.sender?.id !== user.id &&
        !m.isRead &&
        !markedReadRef.current.has(m.id)
    );

    if (unreadIncoming.length === 0) return;

    for (const msg of unreadIncoming) {
      markedReadRef.current.add(msg.id);
      directMessageService
        .markAsRead(activeConversation.id, msg.id)
        .then(() => {
          setMessages((prev) =>
            prev.map((item) => (item.id === msg.id ? { ...item, isRead: true } : item))
          );
          setConversations((prev) =>
            prev.map((c) =>
              c.id === activeConversation.id
                ? { ...c, unreadCount: Math.max(0, (c.unreadCount || 1) - 1) }
                : c
            )
          );
        })
        .catch(() => {
          // Allow quiet retry on next refresh
          markedReadRef.current.delete(msg.id);
        });
    }
  }, [messages, activeConversation?.id, user?.id]);

  // Auto-scroll to bottom
  useEffect(() => {
    if (streamRef.current && !loadingMore) {
      streamRef.current.scrollTop = streamRef.current.scrollHeight;
    }
  }, [messages, loadingMore]);

  // Send Direct Message via real-time STOMP
  const handleSend = async () => {
    const text = inputText.trim();
    if (!text && !pendingAttachment) return;
    if (isSending || !activeConversation?.id) return;

    stopTypingImmediately();
    setIsSending(true);
    setSendError(null);
    try {
      await sendDirectMessage(activeConversation.id, text || (pendingAttachment?.name ?? ''), pendingAttachment ? {
        attachmentUrl: pendingAttachment.url,
        attachmentName: pendingAttachment.name,
        attachmentType: pendingAttachment.type,
        attachmentSize: pendingAttachment.size,
      } : undefined);
      setInputText('');
      setPendingAttachment(null);
      setAttachmentError(null);
    } catch (err) {
      setSendError(err.message || 'Unable to send message. Please retry.');
    } finally {
      setIsSending(false);
    }
  };

  const handleFileSelect = async (e) => {
    const file = e.target.files?.[0];
    if (!file || !activeConversation?.id) return;
    setAttachmentError(null);
    setAttachmentUploading(true);
    try {
      const form = new FormData();
      form.append('file', file);
      const result = await apiRequest(
        `/api/dm/conversations/${activeConversation.id}/attachments`,
        { method: 'POST', body: form }
      );
      setPendingAttachment({
        url: result.downloadUrl,
        name: result.originalFilename,
        type: result.contentType,
        size: result.fileSize,
      });
    } catch (err) {
      setAttachmentError(err?.message || 'File upload failed.');
    } finally {
      setAttachmentUploading(false);
      if (fileInputRef.current) fileInputRef.current.value = '';
    }
  };

  const handleKeyDown = (e) => {
    if (e.key === 'Enter' && !e.shiftKey) {
      e.preventDefault();
      handleSend();
    }
  };

  // Open New Conversation modal
  const handleOpenNewModal = async () => {
    setShowNewModal(true);
    setModalError(null);
    setSelectedMemberId('');
    setMemberSearchQuery('');
    if (workspaceId) {
      setLoadingMembers(true);
      try {
        const members = await directMessageService.getWorkspaceMembers(workspaceId);
        // Exclude current user from candidate recipients
        const eligible = Array.isArray(members)
          ? members.filter((m) => m.id !== user?.id)
          : [];
        setWorkspaceMembers(eligible);
        if (eligible.length > 0) {
          setSelectedMemberId(String(eligible[0].id));
        }
      } catch (err) {
        setModalError(err.message || 'Failed to load workspace members');
      } finally {
        setLoadingMembers(false);
      }
    }
  };

  // Start or open conversation from modal
  const handleStartConversation = async (e) => {
    e.preventDefault();
    if (!selectedMemberId) {
      setModalError('Please select a teammate');
      return;
    }

    setIsStartingConv(true);
    setModalError(null);
    try {
      const conv = await directMessageService.getOrCreateConversation(selectedMemberId);
      setShowNewModal(false);

      // Check if conversation already in state
      setConversations((prev) => {
        const exists = prev.some((c) => c.id === conv.id);
        return exists ? prev : [conv, ...prev];
      });

      setActiveConversation(conv);
      navigate(`/dm?id=${conv.id}`, { replace: true });
    } catch (err) {
      setModalError(err.message || 'Failed to start conversation');
    } finally {
      setIsStartingConv(false);
    }
  };

  const activePeer = getPeer(activeConversation);
  const activePeerName = activePeer?.fullName || activePeer?.displayName || activePeer?.email || 'Teammate';
  const activePeerInitials = activePeer?.initials || 'U';
  const isPeerOnline = activePeer?.id ? isUserOnline(activePeer.id) : false;

  const filteredConversations = conversations.filter((c) => {
    if (!searchQuery.trim()) return true;
    const peer = getPeer(c);
    const name = peer?.fullName || peer?.displayName || peer?.email || '';
    return name.toLowerCase().includes(searchQuery.toLowerCase());
  });

  return (
    <div className="app-layout">
      <Sidebar />
      <main className="main-content chat-layout" style={{ display: 'flex', flexDirection: 'row', overflow: 'hidden' }}>
        {/* Left-hand Conversations Browser Panel */}
        <div
          style={{
            width: '280px',
            flexShrink: 0,
            display: 'flex',
            flexDirection: 'column',
            borderRight: '1px solid #E2E8F0',
            background: 'var(--color-surface-container-lowest)',
            overflow: 'hidden',
          }}
        >
          <div style={{ padding: '1rem', borderBottom: '1px solid #E2E8F0', display: 'flex', flexDirection: 'column', gap: '10px' }}>
            <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between' }}>
              <h1 style={{ margin: 0, fontSize: '1rem', fontWeight: 700, color: 'var(--color-on-surface)' }}>
                Direct Messages
              </h1>
              <button
                className="btn btn-primary"
                style={{ padding: '4px 10px', fontSize: '0.75rem', gap: '4px' }}
                onClick={handleOpenNewModal}
              >
                <span className="material-symbols-outlined" style={{ fontSize: '16px' }}>add</span>New
              </button>
            </div>

            <div style={{ position: 'relative' }}>
              <span
                className="material-symbols-outlined"
                style={{ position: 'absolute', left: '8px', top: '7px', fontSize: '16px', color: 'var(--color-outline)' }}
              >
                search
              </span>
              <input
                type="text"
                placeholder="Search conversations..."
                value={searchQuery}
                onChange={(e) => setSearchQuery(e.target.value)}
                style={{
                  width: '100%',
                  padding: '6px 12px 6px 28px',
                  background: 'var(--color-surface)',
                  border: '1px solid #E2E8F0',
                  borderRadius: '0.25rem',
                  fontFamily: 'var(--font-sans)',
                  fontSize: '0.8125rem',
                  outline: 'none',
                  color: 'var(--color-on-surface)',
                }}
              />
            </div>
          </div>

          <div style={{ flex: 1, overflowY: 'auto', padding: '0.5rem' }}>
            {loadingConversations ? (
              <div style={{ padding: '2rem 1rem', textAlign: 'center', color: 'var(--color-on-surface-variant)', fontSize: '0.8125rem' }}>
                Loading conversations...
              </div>
            ) : conversationsError ? (
              <div style={{ padding: '1.5rem 1rem', textAlign: 'center' }}>
                <p style={{ color: 'var(--color-error, #ef4444)', fontSize: '0.8125rem', marginBottom: '8px' }}>
                  {conversationsError}
                </p>
                <button className="btn btn-secondary" style={{ padding: '4px 10px', fontSize: '0.75rem' }} onClick={reloadConversations}>
                  Retry
                </button>
              </div>
            ) : filteredConversations.length === 0 ? (
              <div style={{ padding: '2rem 1rem', textAlign: 'center', color: 'var(--color-outline)', fontSize: '0.8125rem' }}>
                {searchQuery ? 'No matching conversations' : 'No direct messages yet'}
              </div>
            ) : (
              filteredConversations.map((c) => {
                const peer = getPeer(c);
                const peerName = peer?.fullName || peer?.displayName || peer?.email || 'Teammate';
                const peerInitials = peer?.initials || 'U';
                const avatarStyle = peer?.avatarColor
                  ? { background: peer.avatarColor, color: '#FFFFFF' }
                  : undefined;
                const isOnline = peer?.id ? isUserOnline(peer.id) : false;
                const isSelected = activeConversation?.id === c.id;

                return (
                  <div
                    key={c.id}
                    onClick={() => {
                      setActiveConversation(c);
                      navigate(`/dm?id=${c.id}`, { replace: true });
                    }}
                    style={{
                      display: 'flex',
                      alignItems: 'center',
                      gap: '10px',
                      padding: '8px 10px',
                      borderRadius: '0.5rem',
                      background: isSelected ? 'var(--color-surface-container)' : 'transparent',
                      cursor: 'pointer',
                      transition: 'background 0.15s',
                      marginBottom: '2px',
                    }}
                    onMouseEnter={(e) => {
                      if (!isSelected) e.currentTarget.style.background = 'var(--color-surface-container-low)';
                    }}
                    onMouseLeave={(e) => {
                      if (!isSelected) e.currentTarget.style.background = 'transparent';
                    }}
                  >
                    <div style={{ position: 'relative', flexShrink: 0 }}>
                      <div
                        style={{
                          width: '36px',
                          height: '36px',
                          borderRadius: '50%',
                          background: 'var(--color-secondary-fixed)',
                          color: 'var(--color-on-secondary-container)',
                          display: 'flex',
                          alignItems: 'center',
                          justifyContent: 'center',
                          fontSize: '13px',
                          fontWeight: 600,
                          ...avatarStyle,
                        }}
                      >
                        {peer?.avatarUrl ? (
                          <img src={`${BASE_URL}${peer.avatarUrl}`} alt={peerInitials} style={{ width: '100%', height: '100%', borderRadius: '50%', objectFit: 'cover' }} />
                        ) : (
                          peerInitials
                        )}
                      </div>
                      <div
                        className={`status-dot ${isOnline ? 'status-online' : 'status-offline'}`}
                        title={isOnline ? 'Online' : 'Offline'}
                      />
                    </div>
                    <div style={{ flex: 1, minWidth: 0 }}>
                      <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between' }}>
                        <span
                          style={{
                            fontSize: '0.8125rem',
                            fontWeight: 600,
                            color: 'var(--color-on-surface)',
                            overflow: 'hidden',
                            textOverflow: 'ellipsis',
                            whiteSpace: 'nowrap',
                          }}
                        >
                          {peerName}
                        </span>
                        {c.unreadCount > 0 && (
                          <span
                            style={{
                              background: 'var(--color-primary)',
                              color: 'var(--color-on-primary)',
                              borderRadius: '99px',
                              padding: '0 6px',
                              fontSize: '0.6875rem',
                              fontWeight: 700,
                              flexShrink: 0,
                              marginLeft: '4px',
                            }}
                          >
                            {c.unreadCount}
                          </span>
                        )}
                      </div>
                      <div
                        style={{
                          fontSize: '0.6875rem',
                          color: 'var(--color-outline)',
                          overflow: 'hidden',
                          textOverflow: 'ellipsis',
                          whiteSpace: 'nowrap',
                          marginTop: '2px',
                        }}
                      >
                        {c.lastMessage?.content || 'No messages yet'}
                      </div>
                    </div>
                  </div>
                );
              })
            )}
          </div>
        </div>

        {/* Center DM Area */}
        <section className="dm-center">
          {activeConversation ? (
            <>
              <header className="dm-header">
                <div className="dm-peer">
                  <div style={{ position: 'relative', flexShrink: 0 }}>
                    {activePeer?.avatarUrl ? (
                      <img
                        src={`${BASE_URL}${activePeer.avatarUrl}`}
                        alt={activePeerInitials}
                        className="dm-peer-avatar"
                        style={{ objectFit: 'cover' }}
                      />
                    ) : (
                      <div
                        className="dm-peer-avatar"
                        style={activePeer?.avatarColor ? { background: activePeer.avatarColor, color: '#FFFFFF' } : undefined}
                      >
                        {activePeerInitials}
                      </div>
                    )}
                    <div
                      className={`status-dot ${isPeerOnline ? 'status-online' : 'status-offline'}`}
                      title={isPeerOnline ? 'Online' : 'Offline'}
                    />
                  </div>
                  <div style={{ display: 'flex', flexDirection: 'column', minWidth: 0 }}>
                    <h1 style={{ margin: 0, fontSize: '0.875rem', fontWeight: 600, color: 'var(--color-on-surface)' }}>
                      {activePeerName}
                    </h1>
                    <p style={{ margin: 0, fontSize: '0.6875rem', color: isPeerOnline ? '#10B981' : 'var(--color-outline)' }}>
                      {isPeerOnline ? 'Online' : 'Offline'}
                    </p>
                  </div>
                </div>
                <div className="dm-header-actions">
                  <ConnectionStatusBadge />
                  <button
                    className="icon-btn"
                    title={showContext ? 'Hide User Context' : 'Show User Context'}
                    onClick={() => setShowContext(!showContext)}
                  >
                    <span className="material-symbols-outlined text-[18px]">
                      {showContext ? 'right_panel_close' : 'right_panel_open'}
                    </span>
                  </button>
                </div>
              </header>

              <div className="message-stream" ref={streamRef}>
                {hasMore && (
                  <div style={{ textAlign: 'center', margin: '0.5rem 0' }}>
                    <button
                      className="btn btn-secondary"
                      style={{ padding: '4px 12px', fontSize: '0.75rem' }}
                      onClick={loadMoreMessages}
                      disabled={loadingMore}
                    >
                      {loadingMore ? 'Loading earlier messages...' : 'Load earlier messages'}
                    </button>
                  </div>
                )}

                <div className="intro-banner">
                  <div style={{ display: 'flex', alignItems: 'center', gap: '1rem', marginBottom: '12px' }}>
                    <div className="intro-icon">
                      <span className="material-symbols-outlined text-[24px]">person</span>
                    </div>
                    <div>
                      <h3 style={{ margin: 0, fontSize: '1.125rem', fontWeight: 700 }}>{activePeerName}</h3>
                      <p style={{ margin: '2px 0 0', fontSize: '0.8125rem', color: 'var(--color-on-surface-variant)' }}>
                        This is your direct message conversation with {activePeerName}.
                      </p>
                    </div>
                  </div>
                </div>

                <div className="date-divider">
                  <span className="date-label">Messages</span>
                </div>

                {loadingMessages ? (
                  <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'center', flex: 1, color: 'var(--color-on-surface-variant)', fontSize: '0.875rem' }}>
                    Loading messages...
                  </div>
                ) : messagesError ? (
                  <div style={{ display: 'flex', flexDirection: 'column', alignItems: 'center', justifyContent: 'center', flex: 1, gap: '8px' }}>
                    <p style={{ color: 'var(--color-error, #ef4444)', fontSize: '0.875rem' }}>{messagesError}</p>
                    <button className="btn btn-secondary" onClick={reloadMessages}>Retry</button>
                  </div>
                ) : messages.length === 0 ? (
                  <div
                    style={{
                      display: 'flex',
                      flexDirection: 'column',
                      alignItems: 'center',
                      justifyContent: 'center',
                      flex: 1,
                      padding: '3rem',
                      textAlign: 'center',
                      color: 'var(--color-on-surface-variant)',
                    }}
                  >
                    <span className="material-symbols-outlined" style={{ fontSize: '48px', color: 'var(--color-outline)', marginBottom: '12px' }}>
                      chat
                    </span>
                    <p style={{ fontWeight: 600, fontSize: '1rem', color: 'var(--color-on-surface)', margin: '0 0 4px' }}>
                      No messages yet
                    </p>
                    <p style={{ fontSize: '0.875rem', margin: 0 }}>
                      Send a message to begin the conversation with {activePeerName}.
                    </p>
                  </div>
                ) : (
                  messages.map((msg, idx) => {
                    const isSelf = !!(user?.id && msg.sender?.id && String(msg.sender.id) === String(user.id));
                    const senderName = isSelf
                      ? (user?.fullName || user?.name || 'You')
                      : msg.sender?.fullName || msg.sender?.displayName || msg.sender?.email || 'Teammate';
                    const initials = msg.sender?.initials || (isSelf ? (user?.initials || 'Y') : 'U') || 'U';
                    const avatarBg = msg.sender?.avatarColor || 'var(--color-secondary-fixed)';

                    const prevMsg = messages[idx - 1];
                    const isGrouped = prevMsg?.sender?.id && String(prevMsg.sender.id) === String(msg.sender?.id);
                    const anchored = dmSuggestionsByMsgId.get(String(msg.id)) || [];

                    return (
                      <Fragment key={msg.id}>
                      <article
                        id={`dm-msg-${msg.id}`}
                        className={[
                          'message',
                          isSelf ? 'message-own' : 'message-other',
                          isGrouped ? 'message-grouped' : '',
                        ].join(' ')}
                      >
                        {/* Avatar — only for received messages */}
                        {!isSelf && (
                          <div className="message-avatar-wrap">
                            {!isGrouped ? (
                              msg.sender?.avatarUrl
                                ? <img src={`${BASE_URL}${msg.sender.avatarUrl}`} alt={initials} className="message-avatar" style={{ objectFit: 'cover' }} />
                                : <div className="message-avatar" style={{ background: avatarBg, color: '#fff' }}>{initials}</div>
                            ) : (
                              <div className="message-avatar message-avatar-ghost" />
                            )}
                          </div>
                        )}

                        <div className="message-body">
                          {!isGrouped && !isSelf && (
                            <div className="message-meta-row">
                              <span className="message-author">{senderName}</span>
                            </div>
                          )}
                          <div className={`message-bubble ${isSelf ? 'bubble-own' : 'bubble-other'}`}>
                            {msg.content && <p className="message-text">{msg.content}</p>}
                            {msg.attachmentUrl && (
                              msg.attachmentType?.startsWith('image/')
                                ? (
                                  <a
                                    href={`${BASE_URL}${msg.attachmentUrl}`}
                                    target="_blank"
                                    rel="noreferrer"
                                    style={{ display: 'block', marginTop: msg.content ? '6px' : '0' }}
                                  >
                                    <img
                                      src={`${BASE_URL}${msg.attachmentUrl}`}
                                      alt={msg.attachmentName || 'Attachment'}
                                      className="message-img-attach"
                                    />
                                  </a>
                                )
                                : <a href={`${BASE_URL}${msg.attachmentUrl}`} target="_blank" rel="noreferrer"
                                    className={`attachment-pill ${isSelf ? 'attachment-pill-own' : ''}`}>
                                    <span className="material-symbols-outlined" style={{ fontSize: '15px', flexShrink: 0 }}>attach_file</span>
                                    <span className="attachment-pill-name">{msg.attachmentName}</span>
                                  </a>
                            )}
                          </div>
                          <div className={`message-footer-row ${isSelf ? 'message-footer-own' : ''}`}>
                            {(msg.isEdited || msg.edited) && (
                              <span className="message-edited-tag">(edited)</span>
                            )}
                            <span className="message-time">{formatTime(msg.createdAt)}</span>
                            {isSelf && (
                              <span
                                className={`material-symbols-outlined message-read-icon ${msg.isRead ? 'is-read' : ''}`}
                                title={msg.isRead ? 'Read' : 'Sent'}
                              >
                                {msg.isRead ? 'done_all' : 'done'}
                              </span>
                            )}
                          </div>
                        </div>
                      </article>
                      {anchored.length > 0 && (
                        <div className="action-suggestions-stack">
                          {anchored.map((sug) => (
                            <ActionSuggestionCard
                              key={sug.id}
                              suggestion={sug}
                              workspaceMembers={activeConversation?.participants || []}
                              inFlight={dmSuggestionInFlightIds.has(sug.id)}
                              error={dmSuggestionErrors[sug.id]}
                              onAccept={acceptDmSuggestion}
                              onEdit={updateDmSuggestion}
                              onReject={rejectDmSuggestion}
                              onJumpToMessage={(id) => jumpToConversationMessage('dm-msg-', id)}
                            />
                          ))}
                        </div>
                      )}
                      </Fragment>
                    );
                  })
                )}
                {dmUnanchoredSuggestions.length > 0 && (
                  <div className="action-suggestions-stack">
                    {dmUnanchoredSuggestions.map((sug) => (
                      <ActionSuggestionCard
                        key={sug.id}
                        suggestion={sug}
                        workspaceMembers={activeConversation?.participants || []}
                        inFlight={dmSuggestionInFlightIds.has(sug.id)}
                        error={dmSuggestionErrors[sug.id]}
                        onAccept={acceptDmSuggestion}
                        onEdit={updateDmSuggestion}
                        onReject={rejectDmSuggestion}
                        onJumpToMessage={(id) => jumpToConversationMessage('dm-msg-', id)}
                      />
                    ))}
                  </div>
                )}
              </div>

              {sendError && (
                <div style={{ padding: '6px 1.5rem', background: '#fee2e2', color: '#b91c1c', fontSize: '0.75rem', display: 'flex', alignItems: 'center', justifyContent: 'space-between' }}>
                  <span>{sendError}</span>
                  <button className="icon-btn" onClick={() => setSendError(null)}>
                    <span className="material-symbols-outlined" style={{ fontSize: '14px' }}>close</span>
                  </button>
                </div>
              )}

              {/* Typing indicator */}
              {isAnyoneTyping && (
                <div
                  className="typing-indicator"
                  style={{
                    padding: '4px 1.5rem',
                    fontSize: '0.75rem',
                    color: 'var(--color-outline)',
                    fontStyle: 'italic',
                    display: 'flex',
                    alignItems: 'center',
                    gap: '6px',
                  }}
                >
                  <span style={{ letterSpacing: '2px', fontWeight: 700, color: 'var(--color-primary)' }}>•••</span>
                  <span>{typingLabel}</span>
                </div>
              )}

              <footer className="composer">
                <div className="composer-box">
                  {pendingAttachment && (
                    <div style={{ display: 'flex', alignItems: 'center', gap: '8px', padding: '6px 10px', background: 'var(--color-surface-container)', borderRadius: '0.375rem', marginBottom: '6px', fontSize: '0.8125rem' }}>
                      {pendingAttachment.type?.startsWith('image/') ? (
                        <img src={`${BASE_URL}${pendingAttachment.url}`} alt="preview" style={{ height: '40px', borderRadius: '4px', objectFit: 'cover' }} />
                      ) : (
                        <span className="material-symbols-outlined" style={{ fontSize: '20px', color: 'var(--color-primary)' }}>attach_file</span>
                      )}
                      <span style={{ flex: 1, overflow: 'hidden', textOverflow: 'ellipsis', whiteSpace: 'nowrap' }}>{pendingAttachment.name}</span>
                      <button onClick={() => setPendingAttachment(null)} style={{ background: 'none', border: 'none', cursor: 'pointer', color: 'var(--color-error)', padding: '2px' }}>
                        <span className="material-symbols-outlined" style={{ fontSize: '16px' }}>close</span>
                      </button>
                    </div>
                  )}
                  {attachmentError && <p style={{ margin: '0 0 4px', fontSize: '0.75rem', color: 'var(--color-error)' }}>{attachmentError}</p>}
                  <textarea
                    className="composer-textarea"
                    placeholder={`Message ${activePeerName}...`}
                    rows="2"
                    value={inputText}
                    onChange={(e) => {
                      setInputText(e.target.value);
                      notifyTyping();
                    }}
                    onKeyDown={handleKeyDown}
                    disabled={isSending}
                  ></textarea>
                  <div className="composer-toolbar">
                    <div className="composer-tools" style={{ position: 'relative' }}>
                      <input ref={fileInputRef} type="file" style={{ display: 'none' }} accept="image/*,.pdf,.txt,.csv,.doc,.docx,.zip" onChange={handleFileSelect} />
                      <button className="icon-btn" title="Attach file" onClick={() => fileInputRef.current?.click()} disabled={attachmentUploading}>
                        <span className="material-symbols-outlined text-[18px]">{attachmentUploading ? 'hourglass_empty' : 'attach_file'}</span>
                      </button>
                      <button className="icon-btn" title="Emoji" onClick={() => setShowEmojiPicker(p => !p)}>
                        <span className="material-symbols-outlined text-[18px]">sentiment_satisfied</span>
                      </button>
                      {showEmojiPicker && (
                        <SimpleEmojiPicker
                          onSelect={(emoji) => setInputText(prev => prev + emoji)}
                          onClose={() => setShowEmojiPicker(false)}
                        />
                      )}
                    </div>
                    <div className="composer-send">
                      <button
                        className="send-btn"
                        onClick={handleSend}
                        disabled={isSending || (!inputText.trim() && !pendingAttachment)}
                        style={{ opacity: isSending || (!inputText.trim() && !pendingAttachment) ? 0.6 : 1 }}
                      >
                        <span>{isSending ? 'Sending...' : 'Send'}</span>
                        <span className="material-symbols-outlined" style={{ fontSize: '16px' }}>send</span>
                      </button>
                    </div>
                  </div>
                </div>
              </footer>
            </>
          ) : (
            <div
              style={{
                display: 'flex',
                flexDirection: 'column',
                alignItems: 'center',
                justifyContent: 'center',
                flex: 1,
                padding: '3rem',
                textAlign: 'center',
                color: 'var(--color-on-surface-variant)',
              }}
            >
              <span className="material-symbols-outlined" style={{ fontSize: '56px', color: 'var(--color-outline)', marginBottom: '16px' }}>
                chat
              </span>
              <h2 style={{ fontSize: '1.25rem', fontWeight: 700, color: 'var(--color-on-surface)', margin: '0 0 8px' }}>
                No Conversation Selected
              </h2>
              <p style={{ maxWidth: '360px', fontSize: '0.875rem', marginBottom: '1.5rem' }}>
                {conversations.length === 0
                  ? 'You have no direct conversations yet. Start a 1-to-1 conversation with a teammate.'
                  : 'Select a conversation from the left to start messaging.'}
              </p>
              <button className="btn btn-primary" onClick={handleOpenNewModal}>
                <span className="material-symbols-outlined" style={{ fontSize: '18px' }}>add</span>
                Start Conversation
              </button>
            </div>
          )}
        </section>

        {/* Right User Context Panel */}
        <aside className={`context-panel ${showContext && activeConversation ? '' : 'hidden'}`}>
          <div className="context-panel-header">
            <h2 style={{ fontSize: '0.875rem', fontWeight: 600, margin: 0 }}>User Context</h2>
          </div>
          <div style={{ paddingBottom: '1.5rem' }}>
            <div className="profile-card" style={{ margin: '1rem' }}>
              <div style={{ position: 'relative', display: 'inline-block', margin: '0 auto' }}>
                {activePeer?.avatarUrl ? (
                  <img
                    src={`${BASE_URL}${activePeer.avatarUrl}`}
                    alt={activePeerInitials}
                    className="profile-avatar"
                    style={{ objectFit: 'cover' }}
                  />
                ) : (
                  <div
                    className="profile-avatar"
                    style={activePeer?.avatarColor ? { background: activePeer.avatarColor, color: '#FFFFFF' } : undefined}
                  >
                    {activePeerInitials}
                  </div>
                )}
                <div
                  className={`status-dot ${isPeerOnline ? 'status-online' : 'status-offline'}`}
                  style={{ width: '10px', height: '10px', bottom: '0px', right: '0px' }}
                  title={isPeerOnline ? 'Online' : 'Offline'}
                />
              </div>
              <h3 className="profile-name" style={{ marginTop: '8px' }}>{activePeerName}</h3>
              <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'center', gap: '6px', marginTop: '2px' }}>
                <span
                  style={{
                    width: '7px',
                    height: '7px',
                    borderRadius: '50%',
                    background: isPeerOnline ? '#10B981' : '#94A3B8',
                  }}
                />
                <span style={{ fontSize: '0.75rem', color: isPeerOnline ? '#10B981' : 'var(--color-outline)', fontWeight: 500 }}>
                  {isPeerOnline ? 'Online' : 'Offline'}
                </span>
              </div>
              <p className="profile-role" style={{ marginTop: '4px' }}>{activePeer?.role || 'Teammate'}</p>
              {activePeer?.email && (
                <p style={{ fontSize: '0.75rem', color: 'var(--color-outline)', margin: '4px 0 0' }}>
                  {activePeer.email}
                </p>
              )}
            </div>

            <div className="context-section" style={{ marginTop: '1.5rem' }}>
              <div className="context-section-header" style={{ marginBottom: '6px' }}>
                <span>Conversation Insights</span>
                {dmInsights.filter(i => i.reviewStatus === 'PENDING').length > 0 && (
                  <span style={{ marginLeft: '6px', background: 'var(--color-primary)', color: '#fff', borderRadius: '999px', padding: '1px 6px', fontSize: '0.625rem', fontWeight: 700 }}>
                    {dmInsights.filter(i => i.reviewStatus === 'PENDING').length}
                  </span>
                )}
              </div>

              {/* Tab switcher */}
              <div style={{ display: 'flex', borderBottom: '1px solid var(--color-outline-variant)', marginBottom: '8px' }}>
                {['insights', 'summary'].map((tab) => (
                  <button
                    key={tab}
                    onClick={() => setDmInsightTab(tab)}
                    style={{
                      flex: 1,
                      padding: '6px 0',
                      fontSize: '0.6875rem',
                      fontWeight: dmInsightTab === tab ? 700 : 400,
                      color: dmInsightTab === tab ? 'var(--color-primary)' : 'var(--color-on-surface-variant)',
                      borderBottom: dmInsightTab === tab ? '2px solid var(--color-primary)' : '2px solid transparent',
                      background: 'none',
                      border: 'none',
                      cursor: 'pointer',
                      textTransform: 'capitalize',
                    }}
                  >
                    {tab === 'summary' ? (
                      <span style={{ display: 'inline-flex', alignItems: 'center', gap: '4px' }}>
                        Summary
                        {dmSummaryStale && (
                          <span title="New messages — summary may be outdated"
                            style={{ width: '5px', height: '5px', borderRadius: '50%', background: '#f59e0b', display: 'inline-block' }} />
                        )}
                      </span>
                    ) : (
                      <span>
                        Insights
                        {dmInsights.filter(i => i.reviewStatus === 'PENDING').length > 0 && (
                          <span style={{ marginLeft: '3px', background: 'var(--color-primary)', color: '#fff', borderRadius: '999px', padding: '1px 4px', fontSize: '0.5rem', fontWeight: 700 }}>
                            {dmInsights.filter(i => i.reviewStatus === 'PENDING').length}
                          </span>
                        )}
                      </span>
                    )}
                  </button>
                ))}
              </div>

              {dmInsightTab === 'insights' ? (
                dmInsightLoading ? (
                  <p style={{ fontSize: '0.75rem', color: 'var(--color-outline)', textAlign: 'center', margin: '12px 0' }}>Loading…</p>
                ) : dmInsights.length === 0 ? (
                  <div style={{ padding: '1rem', background: 'var(--color-surface-container-low)', borderRadius: '0.5rem', textAlign: 'center' }}>
                    <span className="material-symbols-outlined" style={{ fontSize: '24px', color: 'var(--color-outline)' }}>auto_awesome</span>
                    <p style={{ margin: '4px 0 0', fontSize: '0.75rem', color: 'var(--color-outline)' }}>No insights yet</p>
                  </div>
                ) : (
                  <div style={{ display: 'flex', flexDirection: 'column', gap: '6px' }}>
                    {dmInsights.map((insight) => {
                      const meta = INSIGHT_META[insight.insightType] || INSIGHT_META.TASK;
                      const isPending = insight.reviewStatus === 'PENDING';
                      const isInFlight = dmInFlight.has(insight.id);
                      const cardError = dmReviewError[insight.id];
                      const hasSource = !!insight.sourceDmMessageId;
                      return (
                        <div
                          key={insight.id}
                          style={{
                            background: 'var(--color-surface-container-low)',
                            borderRadius: '0.5rem',
                            padding: '0.5rem 0.625rem',
                            borderLeft: `3px solid ${meta.color}`,
                            opacity: isPending ? 1 : 0.65,
                          }}
                        >
                          <div style={{ display: 'flex', alignItems: 'flex-start', gap: '6px' }}>
                            <span className="material-symbols-outlined" style={{ fontSize: '14px', color: meta.color, flexShrink: 0, marginTop: '2px' }}>{meta.icon}</span>
                            <div style={{ flex: 1, minWidth: 0 }}>
                              <div style={{ display: 'flex', alignItems: 'center', gap: '4px', marginBottom: '2px' }}>
                                <span style={{ fontSize: '0.5625rem', fontWeight: 700, color: meta.color, textTransform: 'uppercase' }}>{meta.label}</span>
                                <span style={{ fontSize: '0.5rem', color: 'var(--color-outline)', background: 'var(--color-surface-container)', padding: '1px 3px', borderRadius: '999px' }}>{insight.confidenceLabel}</span>
                                {insight.reviewStatus === 'ACCEPTED' && <span style={{ fontSize: '0.5rem', color: '#10b981' }}>✓</span>}
                              </div>
                              <p style={{ margin: 0, fontSize: '0.75rem', fontWeight: 500, color: 'var(--color-on-surface)', lineHeight: 1.3 }}>{insight.title}</p>
                              {insight.eventDate && (
                                <p style={{ margin: '2px 0 0', fontSize: '0.625rem', color: 'var(--color-outline)' }}>
                                  📅 {insight.eventDate}{insight.eventTime ? ` at ${insight.eventTime}` : ''}
                                </p>
                              )}
                              {insight.assignee && (
                                <p style={{ margin: '2px 0 0', fontSize: '0.625rem', color: 'var(--color-outline)' }}>
                                  👤 {insight.assignee.fullName || insight.assignee.email}
                                </p>
                              )}
                              {insight.sourceQuote && (
                                <p style={{ margin: '3px 0 0', fontSize: '0.625rem', color: 'var(--color-on-surface-variant)', fontStyle: 'italic', borderLeft: '2px solid var(--color-outline-variant)', paddingLeft: '5px' }}>
                                  "{insight.sourceQuote.length > 70 ? insight.sourceQuote.slice(0, 70) + '…' : insight.sourceQuote}"
                                </p>
                              )}
                            </div>
                          </div>
                          <div style={{ display: 'flex', gap: '4px', justifyContent: 'flex-end', marginTop: '5px', flexWrap: 'wrap' }}>
                            {hasSource && (
                              <button
                                onClick={() => handleDmNavigateToSource(insight)}
                                title="View original message"
                                style={{ fontSize: '0.5625rem', padding: '2px 5px', borderRadius: '4px', border: '1px solid var(--color-outline-variant)', background: 'transparent', cursor: 'pointer', color: 'var(--color-primary)', display: 'flex', alignItems: 'center', gap: '2px' }}
                              >
                                <span className="material-symbols-outlined" style={{ fontSize: '11px' }}>open_in_new</span>View
                              </button>
                            )}
                            {isPending && (
                              <>
                                <button
                                  onClick={() => handleDmDismiss(insight.id)}
                                  disabled={isInFlight}
                                  style={{ fontSize: '0.625rem', padding: '2px 6px', borderRadius: '4px', border: '1px solid var(--color-outline-variant)', background: 'transparent', cursor: isInFlight ? 'not-allowed' : 'pointer', color: 'var(--color-on-surface-variant)', opacity: isInFlight ? 0.5 : 1 }}
                                >{isInFlight ? '…' : 'Dismiss'}</button>
                                <button
                                  onClick={() => handleDmAccept(insight.id)}
                                  disabled={isInFlight}
                                  style={{ fontSize: '0.625rem', padding: '2px 6px', borderRadius: '4px', border: 'none', background: 'var(--color-primary)', cursor: isInFlight ? 'not-allowed' : 'pointer', color: '#fff', opacity: isInFlight ? 0.5 : 1 }}
                                >{isInFlight ? '…' : 'Accept'}</button>
                              </>
                            )}
                          </div>
                          {cardError && (
                            <p style={{ margin: '3px 0 0', fontSize: '0.5625rem', color: 'var(--color-error, #ef4444)' }}>{cardError}</p>
                          )}
                        </div>
                      );
                    })}
                  </div>
                )
              ) : (
                /* Summary tab */
                <ConversationSummaryPanel
                  summary={dmSummaryData}
                  loading={dmSummaryLoading}
                  error={dmSummaryError}
                  stale={dmSummaryStale}
                  onGenerate={handleDmSummary}
                  hasSelection={Boolean(activeConversation)}
                  compact
                />
              )}
            </div>

            <div className="context-section" style={{ marginTop: '1.5rem' }}>
              <div className="context-section-header">
                <span>Shared Files</span>
              </div>
              <div style={{ padding: '1rem', background: 'var(--color-surface-container-low)', borderRadius: '0.5rem', textAlign: 'center', color: 'var(--color-outline)', fontSize: '0.8125rem' }}>
                <span className="material-symbols-outlined" style={{ fontSize: '24px', color: 'var(--color-outline)', marginBottom: '4px' }}>
                  folder_open
                </span>
                <p style={{ margin: '4px 0 0', fontSize: '0.75rem' }}>No shared files yet.</p>
              </div>
            </div>

          </div>
        </aside>

        {/* New Direct Message Modal */}
        {showNewModal && (
          <div
            className="modal-backdrop"
            onClick={(e) => {
              if (e.target === e.currentTarget && !isStartingConv) setShowNewModal(false);
            }}
          >
            <div className="modal">
              <div className="modal-header">
                <h2 className="modal-title">New Direct Message</h2>
                <button className="icon-btn" onClick={() => setShowNewModal(false)} disabled={isStartingConv}>
                  <span className="material-symbols-outlined">close</span>
                </button>
              </div>

              {modalError && (
                <div style={{ padding: '8px 12px', background: '#fee2e2', color: '#b91c1c', borderRadius: '4px', fontSize: '0.8125rem', marginBottom: '12px' }}>
                  {modalError}
                </div>
              )}

              <form className="modal-form" onSubmit={handleStartConversation}>
                <div style={{ display: 'flex', flexDirection: 'column', gap: '8px' }}>
                  <label style={{ fontSize: '0.8125rem', fontWeight: 600 }}>Select a Teammate *</label>

                  {/* Search input */}
                  <div style={{ position: 'relative' }}>
                    <span
                      className="material-symbols-outlined"
                      style={{ position: 'absolute', left: '10px', top: '50%', transform: 'translateY(-50%)', fontSize: '18px', color: 'var(--color-outline)' }}
                    >
                      search
                    </span>
                    <input
                      type="text"
                      className="select-input"
                      placeholder="Search members by name or email..."
                      value={memberSearchQuery}
                      onChange={(e) => setMemberSearchQuery(e.target.value)}
                      style={{ paddingLeft: '34px', fontSize: '0.8125rem' }}
                      autoFocus
                    />
                  </div>

                  {/* Member Directory List */}
                  {loadingMembers ? (
                    <div style={{ padding: '24px', textAlign: 'center', fontSize: '0.8125rem', color: 'var(--color-outline)' }}>
                      Loading workspace members...
                    </div>
                  ) : workspaceMembers.length === 0 ? (
                    <div style={{ padding: '24px', textAlign: 'center', fontSize: '0.8125rem', color: 'var(--color-outline)' }}>
                      No other members found in this workspace. Invite teammates to start chatting!
                    </div>
                  ) : (
                    (() => {
                      const filtered = workspaceMembers.filter((m) => {
                        if (!memberSearchQuery.trim()) return true;
                        const q = memberSearchQuery.toLowerCase();
                        const name = (m.fullName || m.displayName || m.email || '').toLowerCase();
                        return name.includes(q) || m.email.toLowerCase().includes(q);
                      });

                      if (filtered.length === 0) {
                        return (
                          <div style={{ padding: '24px', textAlign: 'center', fontSize: '0.8125rem', color: 'var(--color-outline)' }}>
                            No teammates match "{memberSearchQuery}"
                          </div>
                        );
                      }

                      return (
                        <div style={{ maxHeight: '240px', overflowY: 'auto', display: 'flex', flexDirection: 'column', gap: '4px', border: '1px solid var(--color-border)', borderRadius: '0.375rem', padding: '4px' }}>
                          {filtered.map((m) => {
                            const isSelected = selectedMemberId === String(m.id);
                            const online = isUserOnline(m.id);
                            return (
                              <div
                                key={m.id}
                                onClick={() => setSelectedMemberId(String(m.id))}
                                onDoubleClick={handleStartConversation}
                                style={{
                                  display: 'flex',
                                  alignItems: 'center',
                                  justifyContent: 'space-between',
                                  padding: '8px 10px',
                                  borderRadius: '0.375rem',
                                  cursor: 'pointer',
                                  background: isSelected ? 'var(--color-primary-container, #e0e7ff)' : 'transparent',
                                  border: isSelected ? '1px solid var(--color-primary)' : '1px solid transparent',
                                  transition: 'background 0.15s',
                                }}
                              >
                                <div style={{ display: 'flex', alignItems: 'center', gap: '10px', minWidth: 0 }}>
                                  <div style={{ position: 'relative', width: '34px', height: '34px', flexShrink: 0 }}>
                                    <div
                                      style={{
                                        width: '100%',
                                        height: '100%',
                                        borderRadius: '50%',
                                        background: m.avatarColor || 'var(--color-primary)',
                                        color: '#FFFFFF',
                                        display: 'flex',
                                        alignItems: 'center',
                                        justifyContent: 'center',
                                        fontSize: '0.8125rem',
                                        fontWeight: 700,
                                      }}
                                    >
                                      {m.initials || 'U'}
                                    </div>
                                    <span
                                      style={{
                                        position: 'absolute',
                                        bottom: 0,
                                        right: 0,
                                        width: '9px',
                                        height: '9px',
                                        borderRadius: '50%',
                                        background: online ? '#10B981' : '#94A3B8',
                                        border: '1.5px solid white',
                                      }}
                                      title={online ? 'Online' : 'Offline'}
                                    />
                                  </div>

                                  <div style={{ minWidth: 0 }}>
                                    <div style={{ display: 'flex', alignItems: 'center', gap: '6px' }}>
                                      <span style={{ fontSize: '0.8125rem', fontWeight: 600, color: 'var(--color-on-surface)', overflow: 'hidden', textOverflow: 'ellipsis', whiteSpace: 'nowrap' }}>
                                        {m.fullName || m.displayName || m.email}
                                      </span>
                                      {m.role && (
                                        <span
                                          style={{
                                            fontSize: '0.625rem',
                                            padding: '1px 5px',
                                            borderRadius: '4px',
                                            fontWeight: 700,
                                            background: m.role === 'OWNER' ? 'var(--color-primary)' : 'var(--color-surface-container-high)',
                                            color: m.role === 'OWNER' ? '#FFFFFF' : 'var(--color-on-surface-variant)',
                                          }}
                                        >
                                          {m.role}
                                        </span>
                                      )}
                                    </div>
                                    <span style={{ fontSize: '0.6875rem', color: 'var(--color-outline)', overflow: 'hidden', textOverflow: 'ellipsis', whiteSpace: 'nowrap', display: 'block' }}>
                                      {m.email}
                                    </span>
                                  </div>
                                </div>

                                <span
                                  className="material-symbols-outlined"
                                  style={{
                                    fontSize: '20px',
                                    color: isSelected ? 'var(--color-primary)' : 'var(--color-outline)',
                                    flexShrink: 0,
                                  }}
                                >
                                  {isSelected ? 'check_circle' : 'radio_button_unchecked'}
                                </span>
                              </div>
                            );
                          })}
                        </div>
                      );
                    })()
                  )}
                </div>

                <div className="modal-actions" style={{ marginTop: '16px' }}>
                  <button
                    type="submit"
                    className="btn btn-primary"
                    style={{ flex: 1, justifyContent: 'center' }}
                    disabled={isStartingConv || !selectedMemberId || workspaceMembers.length === 0}
                  >
                    {isStartingConv ? 'Starting...' : 'Start Conversation'}
                  </button>
                  <button
                    type="button"
                    className="btn btn-secondary"
                    onClick={() => setShowNewModal(false)}
                    disabled={isStartingConv}
                  >
                    Cancel
                  </button>
                </div>
              </form>
            </div>
          </div>
        )}
      </main>
    </div>
  );
}
