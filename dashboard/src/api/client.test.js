import { afterEach, describe, expect, it, vi } from "vitest";

import { login, request } from "./client";

afterEach(() => {
  vi.unstubAllGlobals();
  document.cookie = "XSRF-TOKEN=; Max-Age=0";
});

describe("api client", () => {
  it("sends the csrf header on mutations and omits it on get", async () => {
    document.cookie = "XSRF-TOKEN=abc";
    const fetchMock = vi.fn(async () => new Response(null, { status: 204 }));
    vi.stubGlobal("fetch", fetchMock);

    await request("/api/v1/admin/plans");
    await request("/api/v1/admin/plans", { method: "POST", body: { code: "TEAM" } });

    expect(fetchMock.mock.calls[0][0]).toBe("/api/v1/admin/plans");
    expect(fetchMock.mock.calls[0][1].credentials).toBe("include");
    expect(fetchMock.mock.calls[0][1].headers["X-XSRF-TOKEN"]).toBeUndefined();
    expect(fetchMock.mock.calls[1][1].headers["X-XSRF-TOKEN"]).toBe("abc");
    expect(fetchMock.mock.calls[1][1].headers["Content-Type"]).toBe("application/json");
  });

  it("posts login as a relative form body", async () => {
    document.cookie = "XSRF-TOKEN=pre";
    const fetchMock = vi.fn(async () => new Response(null, { status: 204 }));
    vi.stubGlobal("fetch", fetchMock);

    await login("admin", "secret");

    expect(fetchMock.mock.calls[0][0]).toBe("/login");
    expect(fetchMock.mock.calls[0][1].headers["Content-Type"]).toBe(
      "application/x-www-form-urlencoded",
    );
    expect(fetchMock.mock.calls[0][1].body).toBe("username=admin&password=secret");
    expect(fetchMock.mock.calls[0][1].headers["X-XSRF-TOKEN"]).toBe("pre");
  });

  it("exposes problem detail and code", async () => {
    vi.stubGlobal(
      "fetch",
      vi.fn(async () =>
        new Response(
          JSON.stringify({
            code: "UNAUTHORIZED",
            detail: "Invalid username or password.",
          }),
          { status: 401, headers: { "Content-Type": "application/problem+json" } },
        ),
      ),
    );

    await expect(login("admin", "nope")).rejects.toMatchObject({
      status: 401,
      code: "UNAUTHORIZED",
      detail: "Invalid username or password.",
    });
  });

  it("rereads the csrf cookie after login", async () => {
    document.cookie = "XSRF-TOKEN=pre";
    const fetchMock = vi.fn(async (url, options) => {
      if (url === "/login" && options.method === "POST") {
        expect(options.headers["X-XSRF-TOKEN"]).toBe("pre");
        document.cookie = "XSRF-TOKEN=post";
        return new Response(null, { status: 204 });
      }
      return new Response("{}", {
        status: 200,
        headers: { "Content-Type": "application/json" },
      });
    });
    vi.stubGlobal("fetch", fetchMock);

    await login("admin", "secret");
    await request("/api/v1/admin/plans/1/policies", {
      method: "POST",
      body: { pathPattern: "/orders" },
    });

    const mutation = fetchMock.mock.calls[1][1];
    expect(mutation.headers["X-XSRF-TOKEN"]).toBe("post");
  });
});
