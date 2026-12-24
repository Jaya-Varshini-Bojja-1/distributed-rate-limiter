import { toggleTheme, useTheme } from "../theme/theme";

export default function ThemeToggle() {
  const dark = useTheme() === "dark";

  // The moon or sun is drawn in styles.css from aria-pressed.
  return (
    <button
      type="button"
      className="theme-toggle"
      aria-label="Dark theme"
      aria-pressed={dark}
      onClick={toggleTheme}
    >
      <span className="theme-icon" aria-hidden="true" />
    </button>
  );
}
