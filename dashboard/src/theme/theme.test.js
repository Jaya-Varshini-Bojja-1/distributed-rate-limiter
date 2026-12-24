import { afterEach, beforeEach, describe, expect, it } from "vitest";

import indexHtml from "../../index.html?raw";
import { installStorage, resetThemeEnvironment, stubSystemTheme } from "../test/themeEnvironment";
import { STORAGE_KEY, resolveTheme, startTheme, storeTheme, toggleTheme } from "./theme";

const bootScript = indexHtml.match(/<script>([\s\S]*?)<\/script>/)[1];

function runBootScript() {
  document.documentElement.removeAttribute("data-theme");
  new Function(bootScript)();
  return document.documentElement.getAttribute("data-theme");
}

function appliedTheme() {
  return document.documentElement.getAttribute("data-theme");
}

let storage = null;
let stopTheme = null;

function start() {
  stopTheme = startTheme();
}

beforeEach(() => {
  storage = installStorage();
});

afterEach(() => {
  stopTheme?.();
  stopTheme = null;
  resetThemeEnvironment();
});

describe("initial theme", () => {
  const cases = [
    { name: "a saved light theme wins over a dark system", saved: "light", system: "dark", expected: "light" },
    { name: "a saved dark theme wins over a light system", saved: "dark", system: "light", expected: "dark" },
    { name: "an unknown saved value falls back to a light system", saved: "blue", system: "light", expected: "light" },
    { name: "an unknown saved value falls back to a dark system", saved: "blue", system: "dark", expected: "dark" },
    { name: "nothing saved follows a light system", system: "light", expected: "light" },
    { name: "nothing saved follows a dark system", system: "dark", expected: "dark" },
    { name: "nothing saved and no matchMedia is dark", expected: "dark" },
    { name: "blocked storage follows a light system", blocked: true, system: "light", expected: "light" },
    { name: "blocked storage and no matchMedia is dark", blocked: true, expected: "dark" },
    { name: "missing storage follows a light system", missing: true, system: "light", expected: "light" },
    { name: "missing storage and no matchMedia is dark", missing: true, expected: "dark" },
  ];

  it.each(cases)("$name", ({ saved, system, blocked, missing, expected }) => {
    if (saved) {
      window.localStorage.setItem(STORAGE_KEY, saved);
    }
    if (system) {
      stubSystemTheme(system);
    }
    if (blocked) {
      storage.block();
    }
    if (missing) {
      storage.remove();
    }

    expect(resolveTheme()).toBe(expected);
    expect(runBootScript()).toBe(expected);
  });

  it("uses the storage key that the inline script reads", () => {
    expect(bootScript).toContain(`"${STORAGE_KEY}"`);
  });
});

describe("startTheme", () => {
  it("applies the resolved theme", () => {
    stubSystemTheme("light");

    start();

    expect(appliedTheme()).toBe("light");
  });

  it("follows system changes while no theme is saved", () => {
    const system = stubSystemTheme("dark");
    start();
    expect(appliedTheme()).toBe("dark");

    system.change("light");
    expect(appliedTheme()).toBe("light");

    system.change("dark");
    expect(appliedTheme()).toBe("dark");
    expect(window.localStorage.getItem(STORAGE_KEY)).toBeNull();
  });

  it("ignores system changes once a theme is saved", () => {
    const system = stubSystemTheme("dark");
    window.localStorage.setItem(STORAGE_KEY, "dark");
    start();

    system.change("light");

    expect(appliedTheme()).toBe("dark");
  });

  it("ignores system changes after a toggle", () => {
    const system = stubSystemTheme("dark");
    start();

    expect(toggleTheme()).toBe("light");
    expect(window.localStorage.getItem(STORAGE_KEY)).toBe("light");

    system.change("light");
    system.change("dark");
    expect(appliedTheme()).toBe("light");
  });

  it("leaves no switching marker behind after a change", () => {
    start();

    toggleTheme();

    expect(appliedTheme()).toBe("light");
    expect(document.documentElement.hasAttribute("data-theme-switching")).toBe(false);
  });

  it("stops listening when stopped", () => {
    const system = stubSystemTheme("dark");
    start();
    expect(system.listenerCount()).toBe(1);

    stopTheme();
    stopTheme = null;

    expect(system.listenerCount()).toBe(0);
  });
});

describe("blocked storage", () => {
  it("reports that the theme was not stored", () => {
    storage.block();

    expect(storeTheme("light")).toBe(false);
  });

  it("still switches the theme and keeps the choice on this page", () => {
    const system = stubSystemTheme("dark");
    storage.block();
    start();

    expect(toggleTheme()).toBe("light");
    expect(appliedTheme()).toBe("light");

    system.change("light");
    system.change("dark");
    expect(appliedTheme()).toBe("light");

    expect(toggleTheme()).toBe("dark");
    expect(appliedTheme()).toBe("dark");
  });
});
