import { useEffect, useRef } from 'react';
import ConversationCloud from './ConversationCloud';
import ConversationFlashcard from './ConversationFlashcard';
import TalksyCore from './TalksyCore';
import TaskOutputCard from './TaskOutputCard';
import MeetingOutputCard from './MeetingOutputCard';
import SummaryOutputCard from './SummaryOutputCard';

const STREAM_MESSAGES = [
  { id: 'dan', sender: 'Dan', text: 'The API integration is ready.', side: 'left', y: 14, speed: 1.0, curve: -18, depth: 0.78 },
  { id: 'charlie', sender: 'Charlie', text: 'We should document the changes.', side: 'right', y: 18, speed: 0.9, curve: 16, depth: 0.72 },
  { id: 'neha', sender: 'Neha', text: 'Can we schedule a project review?', side: 'left', y: 74, speed: 1.05, curve: -14, depth: 0.82 },
  { id: 'maya', sender: 'Maya', text: 'Design tokens look super clean.', side: 'right', y: 78, speed: 0.95, curve: 14, depth: 0.76 },
  { id: 'liam', sender: 'Liam', text: 'Staging build passed all checks.', side: 'left', y: 44, speed: 1.15, curve: 22, depth: 0.85 },
  { id: 'elena', sender: 'Elena', text: 'Updating the release notes now.', side: 'right', y: 48, speed: 1.1, curve: -20, depth: 0.80 },
];

const SELECTED_MESSAGES = [
  { id: 'sarah', sender: 'Sarah', text: 'Can we finish the homepage this week?', side: 'left', startX: -18, startY: 26, targetX: 28, targetY: 35, rot: -4 },
  { id: 'alex', sender: 'Alex', text: "I'll handle the frontend.", side: 'right', startX: 118, startY: 30, targetX: 72, targetY: 35, rot: 4 },
  { id: 'rahul', sender: 'Rahul', text: "Let's review progress on Sunday.", side: 'left', startX: -18, startY: 62, targetX: 28, targetY: 57, rot: -3 },
  { id: 'alice', sender: 'Alice', text: 'Sunday at 11 works for me.', side: 'right', startX: 118, startY: 66, targetX: 72, targetY: 57, rot: 3 },
];

const CORE_LABELS = [
  'Reading conversation...',
  'Understanding context...',
  'Identifying commitments...',
  'Organising information...',
];

const DURATION = 15000;

const clamp01 = (v) => Math.max(0, Math.min(1, v));
const lerp = (a, b, t) => a + (b - a) * t;
const easeOutCubic = (t) => 1 - Math.pow(1 - t, 3);
const easeInOutCubic = (t) => (t < 0.5 ? 4 * t * t * t : 1 - Math.pow(-2 * t + 2, 3) / 2);

export default function HeroAnimation() {
  const stageRef = useRef(null);
  const captionRef = useRef(null);
  const bgLayerRef = useRef(null);
  const fgLayerRef = useRef(null);
  const bgBubbleRefs = useRef([]);
  const fgBubbleRefs = useRef([]);
  const flashcardRef = useRef(null);
  const flowSvgRef = useRef(null);
  const flowDot1Ref = useRef(null);
  const flowDot2Ref = useRef(null);
  const coreRef = useRef(null);
  const coreStateRef = useRef(null);
  const coreStepRefs = useRef([]);
  const outTaskRef = useRef(null);
  const outMeetingRef = useRef(null);
  const outSummaryRef = useRef(null);

  useEffect(() => {
    const stage = stageRef.current;
    if (!stage) return undefined;

    const motionQuery =
      typeof window !== 'undefined' && window.matchMedia
        ? window.matchMedia('(prefers-reduced-motion: reduce)')
        : null;

    let rafId = null;
    let isVisible = true;
    let elapsedAccum = 0;
    let lastTimestamp = null;

    const setStaticFinal = () => {
      if (captionRef.current) captionRef.current.textContent = 'Ready for approval';
      if (bgLayerRef.current) bgLayerRef.current.style.opacity = '0';
      if (fgLayerRef.current) fgLayerRef.current.style.opacity = '0';
      if (flashcardRef.current) flashcardRef.current.style.opacity = '0';
      if (flowSvgRef.current) flowSvgRef.current.style.opacity = '0';

      if (coreRef.current) {
        coreRef.current.style.opacity = '1';
        coreRef.current.style.transform = 'translateY(0px) scale(1)';
      }
      if (coreStateRef.current) {
        coreStateRef.current.textContent = '3 actionable outcomes ready.';
      }
      coreStepRefs.current.forEach((stepEl) => {
        if (stepEl) stepEl.style.opacity = '1';
      });
      [outTaskRef.current, outMeetingRef.current, outSummaryRef.current].forEach((el) => {
        if (!el) return;
        el.style.opacity = '1';
        el.style.transform = 'translateY(0px) scale(1)';
        el.style.pointerEvents = 'auto';
      });
    };

    const renderFrame = (elapsed) => {
      const stageW = stage.clientWidth || 600;
      const stageH = stage.clientHeight || 620;
      const isCompact = stageW < 540;

      // Global loop crossfade at very end (14.4s - 15s)
      const loopFade = elapsed > 14400 ? 1 - clamp01((elapsed - 14400) / 600) : 1;

      // 1. Incoming background conversation clouds (0s - 10s, keeps flowing during selection/flashcard)
      const bgAlpha = elapsed < 9200 ? 1 : 1 - clamp01((elapsed - 9200) / 800);
      if (bgLayerRef.current) {
        bgLayerRef.current.style.opacity = String(bgAlpha);
      }

      bgBubbleRefs.current.forEach((el, idx) => {
        if (!el) return;
        if (isCompact && idx >= 4) {
          el.style.opacity = '0';
          return;
        }
        const m = STREAM_MESSAGES[idx];
        const cycle = (elapsed * 0.00012 * m.speed + idx * 0.22) % 1;
        const xNorm = m.side === 'left' ? lerp(-0.3, 1.12, cycle) : lerp(1.12, -0.3, cycle);
        const yOffset = Math.sin(cycle * Math.PI) * m.curve;
        const xPx = xNorm * stageW;
        const yPx = (m.y / 100) * stageH + yOffset;
        const rot = m.side === 'left' ? Math.sin(cycle * Math.PI) * 2.5 : Math.sin(cycle * Math.PI) * -2.5;
        el.style.transform = `translate3d(${xPx}px, ${yPx}px, 0) scale(${m.depth}) rotate(${rot}deg)`;
        el.style.opacity = String(Math.sin(cycle * Math.PI) * 0.9);
      });

      // 2. Foreground selected messages (0s - 6.7s)
      if (fgLayerRef.current) {
        if (elapsed < 6700) {
          fgLayerRef.current.style.opacity = '1';
          fgBubbleRefs.current.forEach((el, idx) => {
            if (!el) return;
            const m = SELECTED_MESSAGES[idx];
            const bubbleW = el.offsetWidth || (isCompact ? 158 : 196);
            const halfW = bubbleW / 2;

            let xPct;
            let yPct;
            let sc;
            let rot;
            let op;

            if (elapsed < 3000) {
              const t = easeOutCubic(clamp01(elapsed / 2800));
              xPct = lerp(m.startX, m.targetX, t);
              yPct = lerp(m.startY, m.targetY, t) + Math.sin(t * Math.PI) * -4;
              sc = lerp(0.82, 0.95, t);
              rot = lerp(m.rot * 1.4, m.rot, t);
              op = clamp01(t * 1.5);
            } else if (elapsed < 5000) {
              const t = easeInOutCubic(clamp01((elapsed - 3000) / 1800));
              xPct = m.targetX;
              yPct = m.targetY;
              sc = lerp(0.95, isCompact ? 1.0 : 1.06, t);
              rot = lerp(m.rot, 0, t);
              op = 1;
            } else {
              const t = easeInOutCubic(clamp01((elapsed - 5000) / 1400));
              xPct = lerp(m.targetX, 50, t);
              yPct = lerp(m.targetY, 50, t);
              sc = lerp(isCompact ? 1.0 : 1.06, 0.44, t);
              rot = 0;
              op = elapsed > 6250 ? 1 - clamp01((elapsed - 6250) / 350) : 1;
            }

            let px = (xPct / 100) * stageW - halfW;
            // Clamp horizontally once inside visible stage so text never clips on narrow phones
            if (elapsed >= 2200) {
              px = Math.max(10, Math.min(stageW - bubbleW - 10, px));
            }
            const py = (yPct / 100) * stageH - 34;

            el.style.transform = `translate3d(${px}px, ${py}px, 0) scale(${sc}) rotate(${rot}deg)`;
            el.style.opacity = String(op);
          });
        } else {
          fgLayerRef.current.style.opacity = '0';
        }
      }

      // 3. Flashcard morph expansion & movement toward Talksy Core (6.35s - 9.85s)
      if (flashcardRef.current) {
        if (elapsed >= 6350 && elapsed < 9850) {
          let sc = 1;
          let op = 1;
          let yOff = 0;
          if (elapsed < 7350) {
            const t = clamp01((elapsed - 6350) / 800);
            sc = t < 0.7 ? lerp(0.42, 1.05, easeOutCubic(t / 0.7)) : lerp(1.05, 1.0, (t - 0.7) / 0.3);
            op = clamp01(t * 2.2);
          } else if (elapsed >= 8000) {
            const t = easeInOutCubic(clamp01((elapsed - 8000) / 1600));
            yOff = lerp(0, isCompact ? -135 : -155, t);
            sc = lerp(1.0, 0.28, t);
            op = 1 - clamp01((t - 0.55) / 0.45);
          }
          flashcardRef.current.style.opacity = String(op);
          flashcardRef.current.style.transform = `translate(-50%, calc(-50% + ${yOff}px)) scale(${sc})`;
        } else {
          flashcardRef.current.style.opacity = '0';
        }
      }

      // 4. Data flow SVG dots moving into Talksy Core (8.0s - 9.8s)
      if (flowSvgRef.current && flowDot1Ref.current && flowDot2Ref.current) {
        if (elapsed >= 8000 && elapsed < 9800) {
          const t = clamp01((elapsed - 8000) / 1600);
          flowSvgRef.current.style.opacity = String(Math.sin(t * Math.PI));
          flowDot1Ref.current.setAttribute('cy', String(lerp(300, 130, t)));
          flowDot2Ref.current.setAttribute('cy', String(lerp(300, 130, clamp01(t - 0.16))));
        } else {
          flowSvgRef.current.style.opacity = '0';
        }
      }

      // 5. Talksy Core processing & active state (8.2s - 15s)
      if (coreRef.current) {
        if (elapsed >= 8200) {
          const tIn = easeOutCubic(clamp01((elapsed - 8200) / 600));
          coreRef.current.style.opacity = String(tIn * loopFade);
          coreRef.current.style.transform = `translateY(${lerp(-14, 0, tIn)}px) scale(${lerp(0.93, 1, tIn)})`;

          if (elapsed < 10200) {
            const stepIdx = Math.min(3, Math.floor((elapsed - 8200) / 500));
            if (coreStateRef.current) coreStateRef.current.textContent = CORE_LABELS[stepIdx];
            coreStepRefs.current.forEach((stepEl, i) => {
              if (stepEl) stepEl.style.opacity = i <= stepIdx ? '1' : '0.45';
            });
          } else {
            if (coreStateRef.current) coreStateRef.current.textContent = '3 actionable outcomes ready.';
            coreStepRefs.current.forEach((stepEl) => {
              if (stepEl) stepEl.style.opacity = '1';
            });
          }
        } else {
          coreRef.current.style.opacity = '0';
        }
      }

      // 6. Three output cards rising sequentially (10s - 15s)
      const outputs = [
        { el: outTaskRef.current, start: 10000 },
        { el: outMeetingRef.current, start: 10850 },
        { el: outSummaryRef.current, start: 11700 },
      ];
      outputs.forEach(({ el, start }) => {
        if (!el) return;
        if (elapsed >= start) {
          const t = easeOutCubic(clamp01((elapsed - start) / 700));
          const op = t * loopFade;
          el.style.opacity = String(op);
          el.style.transform = `translateY(${lerp(22, 0, t)}px) scale(${lerp(0.95, 1, t)})`;
          el.style.pointerEvents = op > 0.25 ? 'auto' : 'none';
        } else {
          el.style.opacity = '0';
          el.style.transform = 'translateY(22px) scale(0.95)';
          el.style.pointerEvents = 'none';
        }
      });

      // 7. Public status caption (clean public wording, no internal labels)
      if (captionRef.current) {
        if (elapsed < 3000) captionRef.current.textContent = 'Live conversation stream';
        else if (elapsed < 5000) captionRef.current.textContent = 'Selecting commitments';
        else if (elapsed < 8000) captionRef.current.textContent = 'Conversation flashcard';
        else if (elapsed < 10000) captionRef.current.textContent = 'Talksy Core analyzing';
        else if (elapsed < 13000) captionRef.current.textContent = 'Proposing outcomes';
        else captionRef.current.textContent = 'Ready for approval';
      }
    };

    const tick = (ts) => {
      if (!isVisible || document.hidden) {
        lastTimestamp = null;
        rafId = null;
        return;
      }
      if (lastTimestamp !== null) {
        elapsedAccum = (elapsedAccum + Math.min(ts - lastTimestamp, 100)) % DURATION;
      }
      lastTimestamp = ts;
      renderFrame(elapsedAccum);
      rafId = window.requestAnimationFrame(tick);
    };

    const startLoop = () => {
      if (motionQuery?.matches) {
        setStaticFinal();
        return;
      }
      if (rafId === null && isVisible && !document.hidden) {
        lastTimestamp = null;
        rafId = window.requestAnimationFrame(tick);
      }
    };

    const stopLoop = () => {
      if (rafId !== null) {
        window.cancelAnimationFrame(rafId);
        rafId = null;
      }
      lastTimestamp = null;
    };

    const observer =
      typeof IntersectionObserver !== 'undefined'
        ? new IntersectionObserver(
            (entries) => {
              const entry = entries[0];
              isVisible = Boolean(entry?.isIntersecting);
              if (isVisible) {
                startLoop();
              } else {
                stopLoop();
              }
            },
            { threshold: 0.05 }
          )
        : null;

    if (observer) {
      observer.observe(stage);
    }

    const handleVisibility = () => {
      if (document.hidden) {
        stopLoop();
      } else {
        startLoop();
      }
    };

    const handleMotionChange = () => {
      if (motionQuery?.matches) {
        stopLoop();
        setStaticFinal();
      } else {
        startLoop();
      }
    };

    document.addEventListener('visibilitychange', handleVisibility);
    if (motionQuery?.addEventListener) {
      motionQuery.addEventListener('change', handleMotionChange);
    }

    startLoop();

    return () => {
      stopLoop();
      observer?.disconnect();
      document.removeEventListener('visibilitychange', handleVisibility);
      if (motionQuery?.removeEventListener) {
        motionQuery.removeEventListener('change', handleMotionChange);
      }
    };
  }, []);

  return (
    <div ref={stageRef} className="lp-stage" role="region" aria-label="Interactive Talksy workflow animation">
      {/* Top Status Bar */}
      <div className="lp-stage-topbar">
        <div className="lp-stage-status">
          <span className="lp-pulse-dot" aria-hidden="true" />
          <span ref={captionRef} className="lp-stage-caption">
            Live conversation stream
          </span>
        </div>
        <span className="lp-channel-tag">#product-launch</span>
      </div>

      {/* Background Continuous Conversation Clouds */}
      <div ref={bgLayerRef} className="lp-bg-layer">
        {STREAM_MESSAGES.map((msg, idx) => (
          <ConversationCloud
            key={msg.id}
            ref={(el) => {
              bgBubbleRefs.current[idx] = el;
            }}
            sender={msg.sender}
            text={msg.text}
          />
        ))}
      </div>

      {/* Foreground Selected Bubbles */}
      <div ref={fgLayerRef} className="lp-fg-layer">
        {SELECTED_MESSAGES.map((msg, idx) => (
          <ConversationCloud
            key={msg.id}
            ref={(el) => {
              fgBubbleRefs.current[idx] = el;
            }}
            sender={msg.sender}
            text={msg.text}
            foreground
          />
        ))}
      </div>

      {/* Center Conversation Flashcard */}
      <ConversationFlashcard ref={flashcardRef} />

      {/* Data Flow Connector SVG */}
      <svg
        ref={flowSvgRef}
        className="lp-flow-svg"
        preserveAspectRatio="none"
        viewBox="0 0 600 600"
        aria-hidden="true"
      >
        <path
          d="M 300 300 Q 300 200 300 130"
          fill="none"
          stroke="var(--lp-accent)"
          strokeOpacity="0.6"
          strokeDasharray="6 6"
          strokeWidth="2"
        />
        <circle ref={flowDot1Ref} cx="300" cy="130" r="4" fill="var(--lp-accent)" />
        <circle ref={flowDot2Ref} cx="300" cy="155" r="3" fill="var(--lp-secondary-accent)" />
      </svg>

      {/* Talksy Core */}
      <TalksyCore ref={coreRef} stateRef={coreStateRef} stepRefs={coreStepRefs} />

      {/* Three Intelligence Output Cards (Marketing Preview Only) */}
      <div className="lp-outputs">
        <TaskOutputCard ref={outTaskRef} />
        <MeetingOutputCard ref={outMeetingRef} />
        <SummaryOutputCard ref={outSummaryRef} />
      </div>
    </div>
  );
}
