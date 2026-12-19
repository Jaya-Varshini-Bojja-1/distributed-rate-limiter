import { fireEvent, render, screen } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";

import Policies from "./Policies";

const policy = {
  id: 9,
  planId: 3,
  pathPattern: "/api/orders",
  httpMethod: "POST",
  capacity: 10,
  refillTokens: 10,
  refillPeriodSeconds: 60,
  enabled: true,
  isDefault: false,
  version: 4,
};

describe("Policies", () => {
  it("sends the loaded version when saving", async () => {
    const fetchMock = vi.fn(async (url, options = {}) => {
      if (options.method === "PUT") {
        return new Response(JSON.stringify({ ...policy, version: 5 }), {
          status: 200,
          headers: { "Content-Type": "application/json" },
        });
      }
      return new Response(JSON.stringify([policy]), {
        status: 200,
        headers: { "Content-Type": "application/json" },
      });
    });
    vi.stubGlobal("fetch", fetchMock);

    render(<Policies planId="3" />);
    await screen.findByText("/api/orders");
    fireEvent.click(screen.getByRole("button", { name: "Edit" }));
    fireEvent.click(screen.getByRole("button", { name: "Save policy" }));

    const put = fetchMock.mock.calls.find((call) => call[1]?.method === "PUT");
    expect(put[0]).toBe("/api/v1/admin/plans/3/policies/9");
    expect(JSON.parse(put[1].body).version).toBe(4);
    vi.unstubAllGlobals();
  });
});
