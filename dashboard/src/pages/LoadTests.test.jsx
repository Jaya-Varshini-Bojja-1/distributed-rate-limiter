import { render, screen } from "@testing-library/react";
import { describe, expect, it } from "vitest";

import LoadTests from "./LoadTests";

describe("Load testing", () => {
  it("shows the recorded Docker Desktop run and does not expose a secret or a run control", () => {
    render(<LoadTests />);

    expect(screen.getByText("burst.js")).toBeInTheDocument();
    expect(screen.getByText("deny-storm.js")).toBeInTheDocument();
    expect(screen.getByText("latency.js")).toBeInTheDocument();
    expect(screen.getByText("fail-open.js")).toBeInTheDocument();
    expect(screen.getByText(/median 8\.95 ms/)).toBeInTheDocument();
    expect(screen.getAllByText(/Docker Desktop/).length).toBeGreaterThan(0);
    expect(screen.getByText(/does not start a test/)).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: /run/i })).not.toBeInTheDocument();
    expect(document.body.textContent).not.toMatch(/rlk_/);
    expect(document.body.textContent).not.toMatch(/X-API-Key/);
  });
});
