import { act, fireEvent, render, screen } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it } from "vitest";

import { installStorage, resetThemeEnvironment, stubSystemTheme } from "../test/themeEnvironment";
import { STORAGE_KEY, startTheme } from "../theme/theme";
import Layout from "./Layout";
import ThemeToggle from "./ThemeToggle";

let storage = null;
let stopTheme = null;

// Stands in for a page load: main.jsx starts the theme, then the page renders.
function load(ui = <ThemeToggle />) {
  stopTheme = startTheme();
  return render(ui);
}

function toggle() {
  return screen.getByRole("button", { name: "Dark theme" });
}

function appliedTheme() {
  return document.documentElement.getAttribute("data-theme");
}

beforeEach(() => {
  storage = installStorage();
});

afterEach(() => {
  stopTheme?.();
  stopTheme = null;
  resetThemeEnvironment();
});

describe("ThemeToggle", () => {
  it("is pressed while the dark theme is active", () => {
    load();

    expect(toggle()).toHaveAttribute("aria-pressed", "true");
    expect(appliedTheme()).toBe("dark");
  });

  it("is not pressed when the light theme was saved", () => {
    window.localStorage.setItem(STORAGE_KEY, "light");

    load();

    expect(toggle()).toHaveAttribute("aria-pressed", "false");
    expect(appliedTheme()).toBe("light");
  });

  it("switches the theme and saves the choice", () => {
    load();

    fireEvent.click(toggle());
    expect(toggle()).toHaveAttribute("aria-pressed", "false");
    expect(appliedTheme()).toBe("light");
    expect(window.localStorage.getItem(STORAGE_KEY)).toBe("light");

    fireEvent.click(toggle());
    expect(toggle()).toHaveAttribute("aria-pressed", "true");
    expect(appliedTheme()).toBe("dark");
    expect(window.localStorage.getItem(STORAGE_KEY)).toBe("dark");
  });

  it("restores the saved theme on the next page load", () => {
    stubSystemTheme("dark");
    const { unmount } = load();
    fireEvent.click(toggle());
    unmount();
    stopTheme();
    document.documentElement.removeAttribute("data-theme");

    load();

    expect(toggle()).toHaveAttribute("aria-pressed", "false");
    expect(appliedTheme()).toBe("light");
  });

  it("follows the system preference when nothing is saved", () => {
    stubSystemTheme("light");

    load();

    expect(toggle()).toHaveAttribute("aria-pressed", "false");
    expect(window.localStorage.getItem(STORAGE_KEY)).toBeNull();
  });

  it("updates when the system preference changes and nothing is saved", () => {
    const system = stubSystemTheme("dark");
    load();

    act(() => system.change("light"));
    expect(toggle()).toHaveAttribute("aria-pressed", "false");

    act(() => system.change("dark"));
    expect(toggle()).toHaveAttribute("aria-pressed", "true");
  });

  it("keeps a saved theme when the system preference changes", () => {
    const system = stubSystemTheme("dark");
    window.localStorage.setItem(STORAGE_KEY, "dark");
    load();

    act(() => system.change("light"));

    expect(toggle()).toHaveAttribute("aria-pressed", "true");
    expect(appliedTheme()).toBe("dark");
  });

  it("still renders and switches when storage is blocked", () => {
    storage.block();
    load();
    expect(toggle()).toHaveAttribute("aria-pressed", "true");

    fireEvent.click(toggle());

    expect(toggle()).toHaveAttribute("aria-pressed", "false");
    expect(appliedTheme()).toBe("light");
  });

  it("sits in the top bar beside Log out", () => {
    load(
      <Layout>
        <h1>Page</h1>
      </Layout>,
    );

    const actions = toggle().parentElement;
    expect(actions).toContainElement(screen.getByRole("button", { name: "Log out" }));
    expect(toggle().closest("header")).not.toBeNull();
  });

  it("sits in the public chrome without Log out", () => {
    load(
      <Layout variant="public">
        <h1>Page</h1>
      </Layout>,
    );

    expect(toggle().closest("header")).not.toBeNull();
    expect(screen.queryByRole("button", { name: "Log out" })).toBeNull();
    expect(screen.getByRole("link", { name: "Skip to content" })).toBeInTheDocument();
  });
});
