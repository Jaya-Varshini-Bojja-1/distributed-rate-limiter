import { useState } from "react";

import { request } from "../api/client";
import Problem from "./Problem";

export default function Layout({ children }) {
  const [error, setError] = useState(null);

  async function onLogout() {
    setError(null);
    try {
      await request("/logout", { method: "POST" });
      window.location.assign("/");
    } catch (logoutError) {
      setError(logoutError);
    }
  }

  return (
    <div className="app">
      <header className="top">
        <strong>Rate limiter admin</strong>
        <nav>
          <a href="/plans">Plans</a>
          <a href="/clients">Clients</a>
          <a href="/metrics">Metrics</a>
        </nav>
        <button type="button" onClick={onLogout}>
          Log out
        </button>
      </header>
      <Problem error={error} />
      <main>{children}</main>
    </div>
  );
}
