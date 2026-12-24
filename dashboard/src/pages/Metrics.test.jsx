import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";

import Metrics from "./Metrics";

describe("Overview", () => {
  it("shows cumulative totals and allow/deny shares", async () => {
    const fetchMock = vi.fn(async (url) => {
      if (String(url).endsWith("/summary")) {
        return json({ allowed: 4, denied: 2, failOpen: 1 });
      }
      if (String(url).endsWith("/gateways")) {
        return json([
          { instanceId: "gw-1", snapshotAgeSeconds: 8 },
          { instanceId: "gw-2", snapshotAgeSeconds: 11 },
        ]);
      }
      return json([]);
    });
    vi.stubGlobal("fetch", fetchMock);

    render(<Metrics />);

    expect(await screen.findByText("Allowed: 4")).toBeInTheDocument();
    expect(screen.getByText("Denied: 2")).toBeInTheDocument();
    expect(screen.getByText("Fail-open: 1")).toBeInTheDocument();
    expect(screen.getByText(/allowed is 66\.7% and denied is 33\.3%/)).toBeInTheDocument();
    expect(screen.getByText(/Fail-open is not included/)).toBeInTheDocument();
    expect(screen.getByText("Metric read succeeded.")).toBeInTheDocument();
    expect(screen.getByText(/Throughput is not measured/)).toBeInTheDocument();
    expect(screen.queryByText(/requests\/s/)).not.toBeInTheDocument();
    expect(screen.getByText("gw-1: 8s")).toBeInTheDocument();
    expect(screen.getByText("gw-2: 11s")).toBeInTheDocument();

    fireEvent.click(screen.getByRole("button", { name: "Refresh" }));
    await waitFor(() => expect(fetchMock).toHaveBeenCalledTimes(6));
    vi.unstubAllGlobals();
  });

  it("does not invent a share when allow and deny are zero", async () => {
    vi.stubGlobal("fetch", vi.fn(async (url) => {
      if (String(url).endsWith("/summary")) {
        return json({ allowed: 0, denied: 0, failOpen: 3 });
      }
      if (String(url).endsWith("/gateways")) {
        return json([]);
      }
      return json([]);
    }));

    render(<Metrics />);

    expect(await screen.findByText("No counted decisions are available.")).toBeInTheDocument();
    expect(screen.getByText("Fail-open: 3")).toBeInTheDocument();
    expect(screen.queryByText(/%/)).not.toBeInTheDocument();
    expect(screen.getByText("No snapshot age has been published.")).toBeInTheDocument();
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
    expect(screen.queryByText("Metric read succeeded.")).not.toBeInTheDocument();
    vi.unstubAllGlobals();
  });
});

function json(body, status = 200) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json" },
  });
}
