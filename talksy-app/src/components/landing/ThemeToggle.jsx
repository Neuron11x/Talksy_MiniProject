import { useAppearance } from '../../hooks/useAppearance';

/**
 * ThemeToggle — switches Talksy's shared AppearanceContext between light and dark themes.
 * Persists preference via AppearanceContext (localStorage for public visitors, backend API for authenticated users).
 */
export default function ThemeToggle() {
  const { resolvedTheme, setTheme } = useAppearance();
  const isDark = resolvedTheme === 'dark';

  const handleToggle = () => {
    setTheme(isDark ? 'light' : 'dark');
  };

  return (
    <button
      type="button"
      className="lp-theme-btn"
      onClick={handleToggle}
      aria-label={isDark ? 'Switch to light mode' : 'Switch to dark mode'}
      aria-pressed={isDark}
      title={isDark ? 'Switch to light mode' : 'Switch to dark mode'}
    >
      <span className="material-symbols-outlined" style={{ fontSize: '19px' }} aria-hidden="true">
        {isDark ? 'light_mode' : 'dark_mode'}
      </span>
    </button>
  );
}
