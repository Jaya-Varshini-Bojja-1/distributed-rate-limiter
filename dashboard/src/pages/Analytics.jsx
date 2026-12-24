import CumulativeBars from "../metrics/CumulativeBars";
import { decisionShares, formatShare } from "../metrics/decisionShares";
import { useAdminMetrics } from "../metrics/useAdminMetrics";
import Layout from "../components/Layout";
import Problem from "../components/Problem";

export default function Analytics() {
  const { summary, policies, error, reload } = useAdminMetrics();
  const shares = summary ? decisionShares(summary.allowed, summary.denied) : null;

  return (
    <Layout>
      <h1>Analytics</h1>
      <p className="lede">
        These figures are cumulative counters. Redis keeps them for 24 hours. No historical time series is stored. Counts can be lost or double-counted.
      </p>
      <button type="button" onClick={reload}>Refresh</button>
      <Problem error={error} />
      {summary ? (
        <>
          <CumulativeBars
            allowed={summary.allowed}
            denied={summary.denied}
            failOpen={summary.failOpen}
          />
          {shares ? (
            <p>
              Allowed share {formatShare(shares.allowedShare)}. Denied share {formatShare(shares.deniedShare)}. Fail-open is not part of those shares.
            </p>
          ) : (
            <p>No counted decisions are available.</p>
          )}
        </>
      ) : null}
      <div className="table-wrap">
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
                <td className="mono">{row.pathPattern || ""}</td>
                <td>{row.httpMethod || ""}</td>
                <td>{row.allowed}</td>
                <td>{row.denied}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </Layout>
  );
}
