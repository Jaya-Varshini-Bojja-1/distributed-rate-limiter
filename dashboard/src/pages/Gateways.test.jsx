import { render, screen } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";

import Gateways from "./Gateways";

describe("Gateways", () => {
  it("shows each instance snapshot age", async () => {
    vi.stubGlobal("fetch", vi.fn(async (url) => {
      if (String(url).endsWith("/gateways")) {
        return json([
          { instanceId: "gw-1", snapshotAgeSeconds: 8 },
          { instanceId: "gw-2", snapshotAgeSeconds: 11 },
        ]);
      }
      if (String(url).endsWith("/summary")) {
        return json({ allowed: 0, denied: 0, failOpen: 0 });
      }
      return json([]);
    }));

    render(<Gateways />);

    expect(await screen.findByText("gw-1")).toBeInTheDocument();
    expect(screen.getByText("8")).toBeInTheDocument();
    expect(screen.getByText("gw-2")).toBeInTheDocument();
    expect(screen.getByText("11")).toBeInTheDocument();
    expect(screen.getByText(/not process liveness/)).toBeInTheDocument();
    expect(screen.queryByText(/down/i)).not.toBeInTheDocument();
    vi.unstubAllGlobals();
  });

  it("waits for an empty gateway list before showing that no age was published", async () => {
    let settle;
    const pending = new Promise((resolve) => {
      settle = resolve;
    });
    vi.stubGlobal("fetch", vi.fn((url) => {
      const body = String(url).endsWith("/summary")
        ? { allowed: 0, denied: 0, failOpen: 0 }
        : [];
      return pending.then(() => json(body));
    }));

    render(<Gateways />);

    expect(screen.queryByText("No gateway has published a snapshot age.")).not.toBeInTheDocument();
    settle();
    expect(await screen.findByText("No gateway has published a snapshot age.")).toBeInTheDocument();
    vi.unstubAllGlobals();
  });

  it("does not treat a missing age as a stopped process", async () => {
    vi.stubGlobal("fetch", vi.fn(async (url) => {
      if (String(url).endsWith("/gateways")) {
        return json([]);
      }
      if (String(url).endsWith("/summary")) {
        return json({ allowed: 0, denied: 0, failOpen: 0 });
      }
      return json([]);
    }));

    render(<Gateways />);

    expect(await screen.findByText("No gateway has published a snapshot age.")).toBeInTheDocument();
    expect(screen.queryByText(/down/i)).not.toBeInTheDocument();
    vi.unstubAllGlobals();
  });
});

function json(body, status = 200) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json" },
  });
}
