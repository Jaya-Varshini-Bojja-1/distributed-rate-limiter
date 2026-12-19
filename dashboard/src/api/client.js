export class ApiError extends Error {
  constructor(status, code, detail, errors) {
    super(detail || "Request failed.");
    this.name = "ApiError";
    this.status = status;
    this.code = code || "";
    this.detail = detail || "";
    this.errors = errors || [];
  }
}

export function readCsrf() {
  const parts = document.cookie ? document.cookie.split("; ") : [];
  for (const part of parts) {
    const separator = part.indexOf("=");
    if (separator === -1) {
      continue;
    }
    if (part.slice(0, separator) === "XSRF-TOKEN") {
      return decodeURIComponent(part.slice(separator + 1));
    }
  }
  return "";
}

async function fail(response) {
  let payload = {};
  try {
    payload = await response.json();
  } catch {
    payload = {};
  }
  throw new ApiError(response.status, payload.code, payload.detail, payload.errors);
}

export async function request(path, options = {}) {
  const method = options.method || "GET";
  const headers = { Accept: "application/json" };
  let body;
  if (options.form) {
    headers["Content-Type"] = "application/x-www-form-urlencoded";
    body = options.body instanceof URLSearchParams
      ? options.body.toString()
      : new URLSearchParams(options.body).toString();
  } else if (options.body !== undefined) {
    headers["Content-Type"] = "application/json";
    body = JSON.stringify(options.body);
  }
  if (method !== "GET" && method !== "HEAD") {
    headers["X-XSRF-TOKEN"] = readCsrf();
  }
  const response = await fetch(path, {
    method,
    credentials: "include",
    headers,
    body,
  });
  if (response.status === 204) {
    return null;
  }
  if (!response.ok) {
    await fail(response);
  }
  if (response.status === 205) {
    return null;
  }
  const text = await response.text();
  return text ? JSON.parse(text) : null;
}

export async function ensureCsrf() {
  const response = await fetch("/login", {
    method: "GET",
    credentials: "include",
  });
  if (!response.ok) {
    throw new ApiError(response.status, "", "Could not start a login.", []);
  }
}

export async function login(username, password) {
  const token = readCsrf();
  const response = await fetch("/login", {
    method: "POST",
    credentials: "include",
    headers: {
      Accept: "application/json",
      "Content-Type": "application/x-www-form-urlencoded",
      "X-XSRF-TOKEN": token,
    },
    body: new URLSearchParams({ username, password }).toString(),
  });
  if (response.status === 204) {
    return null;
  }
  await fail(response);
  return null;
}

export async function adminRequest(path, options) {
  try {
    return await request(path, options);
  } catch (error) {
    if (error instanceof ApiError && error.status === 401 && window.location.pathname !== "/") {
      window.location.assign("/");
    }
    throw error;
  }
}
