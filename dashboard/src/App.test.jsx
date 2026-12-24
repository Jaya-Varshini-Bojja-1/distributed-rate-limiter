import { render, screen } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";

import App from "./App";

function json(body, status = 200) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json" },
  });
}

function stubAdminFetch(path) {
  vi.stubGlobal("fetch", vi.fn(async (url, options = {}) => {
    if (url === "/login" && (!options.method || options.method === "GET")) {
      return new Response(null, { status: 204 });
    }
    if (path === "/" && url === "/api/v1/admin/plans") {
      return json({ code: "UNAUTHORIZED", detail: "Authentication is required." }, 401);
    }
    if (String(url).includes("/metrics/summary")) {
      return json({ allowed: 0, denied: 0, failOpen: 0 });
    }
    if (String(url).includes("/metrics/")) {
      return json([]);
    }
    if (String(url).includes("/api-keys")) {
      return json([]);
    }
    if (String(url).match(/\/clients\/\d+$/)) {
      return json({ id: 4, name: "Acme", planId: 1, status: "ACTIVE" });
    }
    if (String(url).includes("/clients")) {
      return json({ content: [], page: 0, totalPages: 0 });
    }
    return json([]);
  }));
}

function renderAt(path) {
  window.history.pushState({}, "", path);
  stubAdminFetch(path.replace(/\/+$/, "") || "/");
  return render(<App />);
}

describe("App", () => {
  afterEach(() => {
    window.history.pushState({}, "", "/");
    document.title = "Rate limiter admin";
    vi.unstubAllGlobals();
  });

  it.each([
    ["/", "Admin login", "Admin login · Rate limiter admin"],
    ["/metrics", "Overview", "Overview · Rate limiter admin"],
    ["/metrics/", "Overview", "Overview · Rate limiter admin"],
    ["/analytics", "Analytics", "Analytics · Rate limiter admin"],
    ["/gateways", "Gateways", "Gateways · Rate limiter admin"],
    ["/load-tests", "Load testing", "Load testing · Rate limiter admin"],
    ["/plans", "Plans", "Plans · Rate limiter admin"],
    ["/clients", "Clients", "Clients · Rate limiter admin"],
  ])("renders %s with its heading and document title", async (path, heading, title) => {
    renderAt(path);

    expect(await screen.findByRole("heading", { level: 1, name: heading })).toBeInTheDocument();
    expect(document.title).toBe(title);
  });

  it("matches nested policy and key routes and titles them", async () => {
    const { unmount } = renderAt("/plans/3/policies");

    expect(await screen.findByRole("heading", { level: 1, name: "Policies" })).toBeInTheDocument();
    expect(document.title).toBe("Policies · Rate limiter admin");
    unmount();

    renderAt("/clients/4/keys");

    expect(await screen.findByRole("heading", { level: 1, name: /API keys/ })).toBeInTheDocument();
    expect(document.title).toBe("API keys · Rate limiter admin");
  });

  it("renders unknown paths in the admin layout", async () => {
    renderAt("/does-not-exist");

    expect(await screen.findByRole("heading", { level: 1, name: "Page not found" })).toBeInTheDocument();
    expect(screen.getByText("This page is not part of the admin UI.")).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "Home" })).toHaveAttribute("href", "/");
    expect(screen.getByRole("navigation", { name: "Primary" })).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Log out" })).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Dark theme" })).toBeInTheDocument();
    expect(document.title).toBe("Page not found · Rate limiter admin");
  });
});
