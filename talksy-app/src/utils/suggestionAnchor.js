/**
 * Groups Smart Action Extraction suggestions by the latest loaded message ID
 * that triggered or confirmed them, leaving unanchored ones in a trailing list.
 */
export function groupSuggestionsByAnchor(suggestions, messages) {
  const byMessageId = new Map();
  const unanchored = [];

  if (!Array.isArray(suggestions) || suggestions.length === 0) {
    return { byMessageId, unanchored };
  }

  const loadedIds = new Set((messages || []).map((m) => String(m.id)));

  for (const s of suggestions) {
    const sourceIds = Array.isArray(s.sourceMessageIds) && s.sourceMessageIds.length > 0
      ? s.sourceMessageIds
      : [s.primaryChannelMessageId || s.primaryDmMessageId].filter(Boolean);

    let anchorId = null;
    for (let i = sourceIds.length - 1; i >= 0; i -= 1) {
      if (loadedIds.has(String(sourceIds[i]))) {
        anchorId = String(sourceIds[i]);
        break;
      }
    }

    if (anchorId) {
      if (!byMessageId.has(anchorId)) {
        byMessageId.set(anchorId, []);
      }
      byMessageId.get(anchorId).push(s);
    } else {
      unanchored.push(s);
    }
  }

  return { byMessageId, unanchored };
}

export function jumpToConversationMessage(elementPrefix, messageId) {
  if (!messageId) return;
  const el = document.getElementById(`${elementPrefix}${messageId}`);
  if (el) {
    el.scrollIntoView({ behavior: 'smooth', block: 'center' });
    el.classList.add('msg-highlight');
    setTimeout(() => el.classList.remove('msg-highlight'), 2500);
  }
}

