import { render, screen } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";

import Metrics from "./Metrics";

describe("Metrics", () => {
  it("shows allowed, denied, fail-open, and policy counts", async () => {
    vi.stubGlobal("fetch", vi.fn(async (url) => {
      if (String(url).endsWith("/summary")) {
        return json({ allowed: 4, denied: 2, failOpen: 1 });
      }
      if (String(url).endsWith("/gateways")) {
        return json([
          { instanceId: "gw-1", snapshotAgeSeconds: 8 },
          { instanceId: "gw-2", snapshotAgeSeconds: 11 },
        ]);
      }
      return json([
        {
          policyId: 9,
          planCode: "FREE",
          pathPattern: "/**",
          httpMethod: "ANY",
          allowed: 4,
          denied: 2,
        },
      ]);
    }));

    render(<Metrics />);

    expect(await screen.findByText("Allowed: 4")).toBeInTheDocument();
    expect(screen.getByText("Denied: 2")).toBeInTheDocument();
    expect(screen.getByText("Fail-open: 1")).toBeInTheDocument();
    expect(screen.getByText("gw-1: 8s")).toBeInTheDocument();
    expect(screen.getByText("gw-2: 11s")).toBeInTheDocument();
    expect(screen.getByText("FREE")).toBeInTheDocument();
    expect(screen.getByText("/**")).toBeInTheDocument();
    vi.unstubAllGlobals();
  });

  it("shows a problem when the metrics read fails", async () => {
    vi.stubGlobal("fetch", vi.fn(async () => json(
      { code: "INTERNAL_ERROR", detail: "Metrics are temporarily unavailable." },
      503,
    )));

    render(<Metrics />);

    expect(await screen.findByRole("alert")).toHaveTextContent("Metrics are temporarily unavailable.");
    expect(screen.getByText("INTERNAL_ERROR")).toBeInTheDocument();
    vi.unstubAllGlobals();
  });
});

function json(body, status = 200) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json" },
  });
}
