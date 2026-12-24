import { fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";

import Layout from "./Layout";

function renderAt(path) {
  window.history.pushState({}, "", path);
  return render(
    <Layout>
      <h1>Page</h1>
    </Layout>,
  );
}

function primaryNav() {
  return screen.getByRole("navigation", { name: "Primary" });
}

function crumbs() {
  return screen.getByRole("navigation", { name: "Breadcrumb" });
}

function stubAssign() {
  const assign = vi.fn();
  Object.defineProperty(window, "location", {
    configurable: true,
    value: { assign, pathname: window.location.pathname },
  });
  return assign;
}

describe("Layout", () => {
  afterEach(() => {
    window.history.pushState({}, "", "/");
    vi.unstubAllGlobals();
    vi.restoreAllMocks();
  });

  it("highlights the parent link on nested routes without marking it as the current page", () => {
    const { unmount } = renderAt("/plans/3/policies");
    const plans = within(primaryNav()).getByRole("link", { name: "Plans" });

    expect(plans).toHaveClass("nav-current");
    expect(plans).not.toHaveAttribute("aria-current");
    expect(within(primaryNav()).getByRole("link", { name: "Clients" })).not.toHaveAttribute("aria-current");
    expect(within(primaryNav()).queryByRole("link", { current: "page" })).toBeNull();
    expect(screen.getAllByRole("heading", { level: 1 })).toHaveLength(1);
    unmount();

    renderAt("/clients/4/keys");
    const clients = within(primaryNav()).getByRole("link", { name: "Clients" });

    expect(clients).toHaveClass("nav-current");
    expect(clients).not.toHaveAttribute("aria-current");
    expect(within(primaryNav()).getByRole("link", { name: "Plans" })).not.toHaveAttribute("aria-current");
    expect(within(primaryNav()).queryByRole("link", { current: "page" })).toBeNull();
  });

  it("marks only the matching top-level link as current", () => {
    renderAt("/metrics");

    expect(within(primaryNav()).getByRole("link", { name: "Overview" })).toHaveAttribute("aria-current", "page");
    expect(within(primaryNav()).getAllByRole("link", { current: "page" })).toHaveLength(1);
  });

  it("renders a breadcrumb trail that includes the current page", () => {
    const { unmount } = renderAt("/metrics");
    const topLevel = within(crumbs()).getByRole("list");

    expect(within(topLevel).getByText("Monitoring")).toBeInTheDocument();
    expect(within(topLevel).getByText("Overview")).toHaveAttribute("aria-current", "page");
    unmount();

    renderAt("/plans/3/policies");
    const nested = within(crumbs());

    expect(nested.getByText("Configuration")).toBeInTheDocument();
    expect(nested.getByRole("link", { name: "Plans" })).toHaveAttribute("href", "/plans");
    expect(nested.getByText("Policies")).toHaveAttribute("aria-current", "page");
  });

  it("makes the skip-link target focusable", () => {
    renderAt("/metrics");

    fireEvent.click(screen.getByRole("link", { name: "Skip to content" }));

    const content = document.getElementById("content");
    expect(content.tagName).toBe("MAIN");
    expect(content).toHaveAttribute("tabindex", "-1");
    content.focus();
    expect(content).toHaveFocus();
  });

  it("closes the menu on Escape and after choosing a link", () => {
    renderAt("/metrics");
    const menu = screen.getByRole("button", { name: "Menu" });

    expect(menu).toHaveAttribute("aria-expanded", "false");
    fireEvent.click(menu);
    expect(menu).toHaveAttribute("aria-expanded", "true");

    fireEvent.keyDown(document, { key: "Escape" });
    expect(menu).toHaveAttribute("aria-expanded", "false");
    expect(menu).toHaveFocus();

    fireEvent.click(menu);
    const link = within(primaryNav()).getByRole("link", { name: "Analytics" });
    link.addEventListener("click", (event) => event.preventDefault());
    fireEvent.click(link);
    expect(menu).toHaveAttribute("aria-expanded", "false");
  });

  it("moves focus to the first primary link when the menu opens", () => {
    renderAt("/metrics");

    fireEvent.click(screen.getByRole("button", { name: "Menu" }));

    expect(within(primaryNav()).getByRole("link", { name: "Overview" })).toHaveFocus();
  });

  it("disables logout while the request is pending and ignores duplicate clicks", async () => {
    let finish;
    const fetchMock = vi.fn(() => new Promise((resolve) => {
      finish = resolve;
    }));
    vi.stubGlobal("fetch", fetchMock);
    const assign = stubAssign();

    renderAt("/metrics");
    const button = screen.getByRole("button", { name: "Log out" });
    fireEvent.click(button);
    fireEvent.click(button);

    expect(button).toBeDisabled();
    expect(fetchMock).toHaveBeenCalledTimes(1);
    expect(fetchMock.mock.calls[0][0]).toBe("/logout");
    expect(fetchMock.mock.calls[0][1].method).toBe("POST");

    finish(new Response(null, { status: 204 }));
    await waitFor(() => expect(assign).toHaveBeenCalledWith("/"));
  });

  it("returns to the login page after a successful logout", async () => {
    vi.stubGlobal("fetch", vi.fn(async () => new Response(null, { status: 204 })));
    const assign = stubAssign();

    renderAt("/metrics");
    fireEvent.click(screen.getByRole("button", { name: "Log out" }));

    await waitFor(() => expect(assign).toHaveBeenCalledWith("/"));
  });

  it("restores the logout button and shows the problem when logout fails", async () => {
    vi.stubGlobal("fetch", vi.fn(async () => new Response(
      JSON.stringify({ code: "FORBIDDEN", detail: "Logout failed." }),
      { status: 403, headers: { "Content-Type": "application/problem+json" } },
    )));

    renderAt("/metrics");
    fireEvent.click(screen.getByRole("button", { name: "Log out" }));

    expect(await screen.findByRole("alert")).toHaveTextContent("Logout failed.");
    expect(screen.getByRole("button", { name: "Log out" })).toBeEnabled();
  });
});
