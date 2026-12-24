import { vi } from "vitest";

// An in-memory localStorage, so the tests do not depend on what the runtime provides.
// block() makes every read and write throw, as a browser does when site data is blocked.
export function installStorage() {
  const values = new Map();
  let blocked = false;

  function guard() {
    if (blocked) {
      throw new DOMException("Storage is blocked", "SecurityError");
    }
  }

  vi.stubGlobal("localStorage", {
    getItem(key) {
      guard();
      return values.has(key) ? values.get(key) : null;
    },
    setItem(key, value) {
      guard();
      values.set(key, String(value));
    },
  });

  return {
    block() {
      blocked = true;
    },
    remove() {
      vi.stubGlobal("localStorage", undefined);
    },
  };
}

// jsdom has no matchMedia. This stands in for the system colour preference.
export function stubSystemTheme(initial) {
  const listeners = new Set();
  const query = {
    matches: initial === "light",
    media: "(prefers-color-scheme: light)",
    addEventListener(type, listener) {
      if (type === "change") {
        listeners.add(listener);
      }
    },
    removeEventListener(type, listener) {
      listeners.delete(listener);
    },
  };
  vi.stubGlobal("matchMedia", () => query);

  return {
    change(next) {
      query.matches = next === "light";
      listeners.forEach((listener) => listener({ matches: query.matches }));
    },
    listenerCount() {
      return listeners.size;
    },
  };
}

export function resetThemeEnvironment() {
  vi.unstubAllGlobals();
  document.documentElement.removeAttribute("data-theme");
}
