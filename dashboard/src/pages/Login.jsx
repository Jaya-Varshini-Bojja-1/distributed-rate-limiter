import { useEffect, useState } from "react";

import { ensureCsrf, login, request } from "../api/client";
import Layout from "../components/Layout";
import Problem from "../components/Problem";

export default function Login() {
  const [username, setUsername] = useState("admin");
  const [password, setPassword] = useState("");
  const [error, setError] = useState(null);
  const [ready, setReady] = useState(false);

  useEffect(() => {
    let cancelled = false;
    (async () => {
      try {
        await ensureCsrf();
        await request("/api/v1/admin/plans");
        window.location.assign("/plans");
      } catch (probeError) {
        if (!cancelled && probeError.status !== 401) {
          setError(probeError);
        }
      } finally {
        if (!cancelled) {
          setReady(true);
        }
      }
    })();
    return () => {
      cancelled = true;
    };
  }, []);

  async function onSubmit(event) {
    event.preventDefault();
    setError(null);
    try {
      await login(username, password);
      window.location.assign("/plans");
    } catch (loginError) {
      setError(loginError);
    }
  }

  return (
    <Layout variant="public">
      <div className="login">
        <h1>Admin login</h1>
        <Problem error={error} />
        <form onSubmit={onSubmit}>
          <label>
            Username
            <input
              name="username"
              autoComplete="username"
              value={username}
              onChange={(event) => setUsername(event.target.value)}
            />
          </label>
          <label>
            Password
            <input
              name="password"
              type="password"
              autoComplete="current-password"
              value={password}
              onChange={(event) => setPassword(event.target.value)}
            />
          </label>
          <button type="submit" disabled={!ready}>
            Log in
          </button>
        </form>
      </div>
    </Layout>
  );
}
