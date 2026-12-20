import { useEffect, useState } from "react";

import { adminRequest } from "../api/client";
import Layout from "../components/Layout";
import Problem from "../components/Problem";

export default function Metrics() {
  const [summary, setSummary] = useState(null);
  const [policies, setPolicies] = useState([]);
  const [gateways, setGateways] = useState([]);
  const [error, setError] = useState(null);

  useEffect(() => {
    let cancelled = false;
    Promise.all([
      adminRequest("/api/v1/admin/metrics/summary"),
      adminRequest("/api/v1/admin/metrics/policies"),
      adminRequest("/api/v1/admin/metrics/gateways"),
    ])
      .then(([nextSummary, nextPolicies, nextGateways]) => {
        if (!cancelled) {
          setSummary(nextSummary);
          setPolicies(nextPolicies);
          setGateways(nextGateways);
        }
      })
      .catch((loadError) => {
        if (!cancelled) {
          setError(loadError);
        }
      });
    return () => {
      cancelled = true;
    };
  }, []);

  return (
    <Layout>
      <h1>Metrics</h1>
      <Problem error={error} />
      {summary ? (
        <ul>
          <li>Allowed: {summary.allowed}</li>
          <li>Denied: {summary.denied}</li>
          <li>Fail-open: {summary.failOpen}</li>
        </ul>
      ) : null}
      <h2>Snapshot age</h2>
      <ul>
        {gateways.map((row) => (
          <li key={row.instanceId}>{row.instanceId}: {row.snapshotAgeSeconds}s</li>
        ))}
      </ul>
      <table>
        <thead>
          <tr>
            <th>Policy</th>
            <th>Plan</th>
            <th>Path</th>
            <th>Method</th>
            <th>Allowed</th>
            <th>Denied</th>
          </tr>
        </thead>
        <tbody>
          {policies.map((row) => (
            <tr key={row.policyId}>
              <td>{row.policyId}</td>
              <td>{row.planCode || ""}</td>
              <td>{row.pathPattern || ""}</td>
              <td>{row.httpMethod || ""}</td>
              <td>{row.allowed}</td>
              <td>{row.denied}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </Layout>
  );
}
