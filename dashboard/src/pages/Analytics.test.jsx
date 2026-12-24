import { render, screen } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";

import Analytics from "./Analytics";

describe("Analytics", () => {
  it("labels cumulative bars and keeps fail-open out of the share", async () => {
    vi.stubGlobal("fetch", vi.fn(async (url) => {
      if (String(url).endsWith("/summary")) {
        return json({ allowed: 4, denied: 2, failOpen: 1 });
      }
      if (String(url).endsWith("/gateways")) {
        return json([]);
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

    const { container } = render(<Analytics />);

    expect(await screen.findByText(/Cumulative counters/)).toBeInTheDocument();
    expect(screen.getAllByText(/No historical time series is stored/).length).toBeGreaterThan(0);
    expect(screen.getByText(/Allowed share 66\.7%/)).toBeInTheDocument();
    expect(screen.getByText(/Denied share 33\.3%/)).toBeInTheDocument();
    expect(screen.getByText("FREE")).toBeInTheDocument();
    expect(screen.getByText("/**")).toBeInTheDocument();
    expect(container.querySelector("svg")).toBeNull();
    expect(container.querySelector(".bar-row .bar-value")).toHaveTextContent("4");
    expect(container.querySelector("[role='img']")).toHaveAttribute("aria-label", expect.stringContaining("Allowed 4"));
    vi.unstubAllGlobals();
  });
});

function json(body, status = 200) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json" },
  });
}
