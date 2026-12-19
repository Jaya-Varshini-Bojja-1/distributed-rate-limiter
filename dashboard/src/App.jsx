import Clients from "./pages/Clients";
import Keys from "./pages/Keys";
import Login from "./pages/Login";
import Metrics from "./pages/Metrics";
import Plans from "./pages/Plans";
import Policies from "./pages/Policies";

function route() {
  const path = window.location.pathname.replace(/\/+$/, "") || "/";
  if (path === "/") {
    return <Login />;
  }
  if (path === "/plans") {
    return <Plans />;
  }
  const policies = path.match(/^\/plans\/(\d+)\/policies$/);
  if (policies) {
    return <Policies planId={policies[1]} />;
  }
  if (path === "/clients") {
    return <Clients />;
  }
  const keys = path.match(/^\/clients\/(\d+)\/keys$/);
  if (keys) {
    return <Keys clientId={keys[1]} />;
  }
  if (path === "/metrics") {
    return <Metrics />;
  }
  return (
    <main>
      <p>This page is not part of the admin UI.</p>
      <a href="/">Home</a>
    </main>
  );
}

export default function App() {
  return route();
}
