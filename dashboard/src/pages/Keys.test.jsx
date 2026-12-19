import { fireEvent, render, screen } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";

import Keys from "./Keys";

describe("Keys", () => {
  it("shows a new api key once and does not store it", async () => {
    const setItem = vi.spyOn(Storage.prototype, "setItem");
    const fetchMock = vi.fn(async (url, options = {}) => {
      if (url.endsWith("/api-keys") && options.method === "POST") {
        return new Response(
          JSON.stringify({
            id: 7,
            label: "ci",
            keyPrefix: "rl_sec",
            apiKey: "rl_secret_once",
            createdAt: "2026-12-19T00:00:00Z",
            warning: "Store this key now.",
          }),
          { status: 201, headers: { "Content-Type": "application/json" } },
        );
      }
      if (url.endsWith("/api-keys")) {
        return new Response(JSON.stringify([]), {
          status: 200,
          headers: { "Content-Type": "application/json" },
        });
      }
      return new Response(JSON.stringify({ id: 4, name: "Acme", planId: 1, status: "ACTIVE" }), {
        status: 200,
        headers: { "Content-Type": "application/json" },
      });
    });
    vi.stubGlobal("fetch", fetchMock);

    render(<Keys clientId="4" />);
    await screen.findByText("Acme", { exact: false });
    fireEvent.click(screen.getByRole("button", { name: "Create key" }));

    expect(await screen.findByText("rl_secret_once")).toBeInTheDocument();
    expect(setItem).not.toHaveBeenCalled();
    setItem.mockRestore();
    vi.unstubAllGlobals();
  });
});
