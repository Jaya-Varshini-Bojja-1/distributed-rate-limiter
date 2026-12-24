import { decisionShares, formatShare } from "../metrics/decisionShares";
import { useAdminMetrics } from "../metrics/useAdminMetrics";
import Layout from "../components/Layout";
import Problem from "../components/Problem";

export default function Metrics() {
  const { summary, gateways, error, reload } = useAdminMetrics();
  const shares = summary ? decisionShares(summary.allowed, summary.denied) : null;

  return (
    <Layout>
      <h1>Overview</h1>
      <p className="lede">Throughput is not measured. The figures below are cumulative counters.</p>
      <button type="button" onClick={reload}>Refresh</button>
      <Problem error={error} />
      {summary ? (
        <>
          <ul className="cards">
            <li className="allowed">Allowed: {summary.allowed}</li>
            <li className="denied">Denied: {summary.denied}</li>
            <li className="fail-open">Fail-open: {summary.failOpen}</li>
          </ul>
          {shares ? (
            <p>
              Of {shares.counted} counted allow and deny decisions, allowed is {formatShare(shares.allowedShare)} and denied is {formatShare(shares.deniedShare)}. Fail-open is not included.
            </p>
          ) : (
            <p>No counted decisions are available.</p>
          )}
          <p className="badge">Metric read succeeded.</p>
          <h2>Snapshot age</h2>
          {gateways.length === 0 ? (
            <p>No snapshot age has been published.</p>
          ) : (
            <ul className="ages">
              {gateways.map((row) => (
                <li key={row.instanceId}>{row.instanceId}: {row.snapshotAgeSeconds}s</li>
              ))}
            </ul>
          )}
          <p><a href="/gateways">Gateway ages</a></p>
        </>
      ) : null}
    </Layout>
  );
}
