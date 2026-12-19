import { render, screen } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";

import Metrics from "./Metrics";

describe("Metrics", () => {
  it("does not call the network", () => {
    const fetchMock = vi.fn();
    vi.stubGlobal("fetch", fetchMock);

    render(<Metrics />);

    expect(screen.getByText(/not available in this milestone/i)).toBeInTheDocument();
    expect(fetchMock).not.toHaveBeenCalled();
    vi.unstubAllGlobals();
  });
});
