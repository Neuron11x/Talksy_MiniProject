/**
 * TalksyLogo — canonical brand SVG + wordmark across the public landing page and app.
 * Uses the exact Stitch vector emblem geometry (transparent SVG canvas).
 *
 * Props:
 *   size       – height in px (default 40). Width scales proportionally (500:380 ratio).
 *   showText   – show "Talksy" wordmark beside the icon (default true)
 *   textSize   – CSS font-size for the wordmark (default '1.125rem')
 *   variant    – 'default' (theme-aware surface) | 'on-accent' (white/contrast on primary blue surface)
 *   className  – optional container CSS class
 */
export default function TalksyLogo({
  size = 40,
  showText = true,
  textSize = '1.125rem',
  variant = 'default',
  className = '',
}) {
  const width = Math.round(size * (500 / 380));
  const isOnAccent = variant === 'on-accent';

  const backBubbleFill = isOnAccent ? '#0D223A' : '#0D223A';
  const frontBubbleFill = isOnAccent ? '#FFFFFF' : '#37637E';
  const connectorFill = isOnAccent ? '#DBEAFE' : '#F1F5F9';
  const bottomNotchFill = isOnAccent ? '#FFFFFF' : '#37637E';
  const wordmarkColor = isOnAccent ? '#FFFFFF' : 'var(--lp-text, var(--color-on-surface))';

  return (
    <div
      className={className}
      style={{ display: 'inline-flex', alignItems: 'center', gap: '8px', flexShrink: 0 }}
    >
      <svg
        xmlns="http://www.w3.org/2000/svg"
        viewBox="0 0 500 380"
        width={width}
        height={size}
        style={{ display: 'block', background: 'transparent', flexShrink: 0 }}
        role="img"
        aria-label="Talksy logo"
      >
        <g id="talksy-emblem" transform="translate(42, 10)">
          {/* 1. Top-Left Deep Midnight Navy Speech Bubble */}
          <path
            className={isOnAccent ? undefined : 'talksy-logo-back-bubble'}
            d="M 96 74
               L 54 12
               C 52.8 10 48.5 10.8 49.2 14.5
               L 70 74
               L 46 74
               A 16 16 0 0 0 30 90
               L 30 228
               A 16 16 0 0 0 46 244
               L 248 244
               A 16 16 0 0 0 264 228
               L 264 90
               A 16 16 0 0 0 248 74
               Z"
            fill={backBubbleFill}
          />

          {/* 2. Bottom-Right Slate-Teal Speech Bubble */}
          <path
            d="M 126 118
               A 16 16 0 0 1 142 102
               L 360 102
               A 16 16 0 0 1 376 118
               L 376 254
               A 16 16 0 0 1 360 270
               L 324 270
               L 342 334
               C 343 338 338.5 340 335.5 337
               L 296 270
               L 142 270
               A 16 16 0 0 1 126 254
               Z"
            fill={frontBubbleFill}
          />

          {/* 3. Overlapping Central Puzzle / Connector Piece */}
          <path
            d="M 144 136
               C 144 129 150 123 157 123
               L 182 123
               A 23 23 0 0 0 228 123
               L 253 123
               C 260 123 266 129 266 136
               L 266 168
               A 21 21 0 0 1 266 210
               L 266 242
               C 266 249 260 255 253 255
               L 228 255
               A 23 23 0 0 0 182 255
               L 157 255
               C 150 255 144 249 144 242
               L 144 210
               A 21 21 0 0 1 144 168
               Z"
            fill={connectorFill}
          />

          {/* Top notch cutout — reveals Navy bubble behind */}
          <path d="M 182 123 A 23 23 0 0 1 228 123 Z" fill={backBubbleFill} />

          {/* Bottom notch cutout — reveals front bubble behind */}
          <path d="M 182 255 A 23 23 0 0 1 228 255 Z" fill={bottomNotchFill} />

          {/* 4. Three Conversation Dots in Warm Amber / Sand */}
          <circle cx="174" cy="189" r="9" fill="#C59B68" />
          <circle cx="205" cy="189" r="9" fill="#C59B68" />
          <circle cx="236" cy="189" r="9" fill="#C59B68" />
        </g>
      </svg>

      {showText && (
        <span
          style={{
            fontFamily: 'var(--font-sans)',
            fontWeight: 700,
            fontSize: textSize,
            letterSpacing: '-0.02em',
            color: wordmarkColor,
            lineHeight: 1,
            userSelect: 'none',
          }}
        >
          Talksy
        </span>
      )}
    </div>
  );
}
