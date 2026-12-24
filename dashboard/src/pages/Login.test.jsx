import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";

import Login from "./Login";

describe("Login", () => {
  it("shows the problem detail when authentication fails", async () => {
    const fetchMock = vi.fn(async (url, options = {}) => {
      if (url === "/login" && options.method === "GET") {
        return new Response(null, { status: 204 });
      }
      if (url === "/api/v1/admin/plans") {
        return new Response(
          JSON.stringify({ code: "UNAUTHORIZED", detail: "Authentication is required." }),
          { status: 401, headers: { "Content-Type": "application/problem+json" } },
        );
      }
      if (url === "/login" && options.method === "POST") {
        return new Response(
          JSON.stringify({ code: "UNAUTHORIZED", detail: "Invalid username or password." }),
          { status: 401, headers: { "Content-Type": "application/problem+json" } },
        );
      }
      throw new Error(`unexpected ${url}`);
    });
    vi.stubGlobal("fetch", fetchMock);

    render(<Login />);
    fireEvent.change(await screen.findByLabelText("Password"), { target: { value: "nope" } });
    await waitFor(() => expect(screen.getByRole("button", { name: "Log in" })).toBeEnabled());
    fireEvent.click(screen.getByRole("button", { name: "Log in" }));

    expect(await screen.findByText("Invalid username or password.")).toBeInTheDocument();
    const post = fetchMock.mock.calls.find((call) => call[1]?.method === "POST");
    expect(post[0]).toBe("/login");
    expect(post[1].body).toContain("username=");
    expect(post[1].body).not.toContain("{");
    vi.unstubAllGlobals();
  });

  it("uses public chrome with a skip link and theme toggle", async () => {
    vi.stubGlobal("fetch", vi.fn(async (url, options = {}) => {
      if (url === "/login" && options.method === "GET") {
        return new Response(null, { status: 204 });
      }
      if (url === "/api/v1/admin/plans") {
        return new Response(
          JSON.stringify({ code: "UNAUTHORIZED", detail: "Authentication is required." }),
          { status: 401, headers: { "Content-Type": "application/problem+json" } },
        );
      }
      throw new Error(`unexpected ${url}`);
    }));

    render(<Login />);

    expect(await screen.findByRole("heading", { name: "Admin login" })).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "Skip to content" })).toHaveAttribute("href", "#content");
    expect(screen.getByRole("button", { name: "Dark theme" })).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Log out" })).toBeNull();
    expect(screen.getAllByRole("main")).toHaveLength(1);
    expect(document.getElementById("content")).toHaveAttribute("tabindex", "-1");
    vi.unstubAllGlobals();
  });
});
