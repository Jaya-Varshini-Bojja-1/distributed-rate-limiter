import { useEffect } from "react";

import Layout from "./components/Layout";
import Analytics from "./pages/Analytics";
import Clients from "./pages/Clients";
import Gateways from "./pages/Gateways";
import Keys from "./pages/Keys";
import LoadTests from "./pages/LoadTests";
import Login from "./pages/Login";
import Metrics from "./pages/Metrics";
import Plans from "./pages/Plans";
import Policies from "./pages/Policies";

function NotFound() {
  return (
    <Layout>
      <h1>Page not found</h1>
      <p>This page is not part of the admin UI.</p>
      <a href="/">Home</a>
    </Layout>
  );
}

function route() {
  const path = window.location.pathname.replace(/\/+$/, "") || "/";
  if (path === "/") {
    return { title: "Admin login", page: <Login /> };
  }
  if (path === "/plans") {
    return { title: "Plans", page: <Plans /> };
  }
  const policies = path.match(/^\/plans\/(\d+)\/policies$/);
  if (policies) {
    return { title: "Policies", page: <Policies planId={policies[1]} /> };
  }
  if (path === "/clients") {
    return { title: "Clients", page: <Clients /> };
  }
  const keys = path.match(/^\/clients\/(\d+)\/keys$/);
  if (keys) {
    return { title: "API keys", page: <Keys clientId={keys[1]} /> };
  }
  if (path === "/metrics") {
    return { title: "Overview", page: <Metrics /> };
  }
  if (path === "/analytics") {
    return { title: "Analytics", page: <Analytics /> };
  }
  if (path === "/gateways") {
    return { title: "Gateways", page: <Gateways /> };
  }
  if (path === "/load-tests") {
    return { title: "Load testing", page: <LoadTests /> };
  }
  return { title: "Page not found", page: <NotFound /> };
}

export default function App() {
  const { title, page } = route();
  useEffect(() => {
    document.title = `${title} · Rate limiter admin`;
  }, [title]);
  return page;
}
