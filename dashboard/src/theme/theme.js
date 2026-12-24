import { useSyncExternalStore } from "react";

// The inline script in index.html applies the same precedence before first paint:
// a saved "light" or "dark", then a system preference for light, then dark.
export const STORAGE_KEY = "rate-limiter-admin.theme";

const LIGHT_QUERY = "(prefers-color-scheme: light)";

const subscribers = new Set();
let stopFollowing = null;
// Set by an explicit toggle. It keeps that choice for the rest of the page's life
// even when the browser refuses to store it.
let chosenOnThisPage = false;

function isTheme(value) {
  return value === "light" || value === "dark";
}

function lightQuery() {
  try {
    return window.matchMedia(LIGHT_QUERY);
  } catch {
    return null;
  }
}

export function readStoredTheme() {
  try {
    const saved = window.localStorage.getItem(STORAGE_KEY);
    return isTheme(saved) ? saved : null;
  } catch {
    return null;
  }
}

export function storeTheme(theme) {
  try {
    window.localStorage.setItem(STORAGE_KEY, theme);
    return true;
  } catch {
    return false;
  }
}

export function systemTheme() {
  return lightQuery()?.matches ? "light" : "dark";
}

export function resolveTheme() {
  return readStoredTheme() ?? systemTheme();
}

export function currentTheme() {
  const applied = document.documentElement.getAttribute("data-theme");
  return isTheme(applied) ? applied : resolveTheme();
}

function applyTheme(theme) {
  const root = document.documentElement;
  if (root.getAttribute("data-theme") !== theme) {
    // Buttons and links have hover transitions. Without this they would trail
    // the rest of the page for a moment when the theme changes.
    root.setAttribute("data-theme-switching", "");
    root.setAttribute("data-theme", theme);
    void window.getComputedStyle(root).color;
    root.removeAttribute("data-theme-switching");
  }
  subscribers.forEach((notify) => notify());
}

export function toggleTheme() {
  const next = currentTheme() === "dark" ? "light" : "dark";
  chosenOnThisPage = true;
  storeTheme(next);
  applyTheme(next);
  return next;
}

// Applies the resolved theme and follows the system preference until the user chooses one.
export function startTheme() {
  applyTheme(resolveTheme());

  if (!stopFollowing) {
    const query = lightQuery();
    const onChange = (event) => {
      if (chosenOnThisPage || readStoredTheme() !== null) {
        return;
      }
      applyTheme(event.matches ? "light" : "dark");
    };
    if (query?.addEventListener) {
      query.addEventListener("change", onChange);
      stopFollowing = () => query.removeEventListener("change", onChange);
    } else {
      stopFollowing = () => {};
    }
  }

  return function stopTheme() {
    stopFollowing?.();
    stopFollowing = null;
    chosenOnThisPage = false;
  };
}

function subscribe(notify) {
  subscribers.add(notify);
  return () => {
    subscribers.delete(notify);
  };
}

export function useTheme() {
  return useSyncExternalStore(subscribe, currentTheme);
}
