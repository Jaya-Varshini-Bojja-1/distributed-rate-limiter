import { useAdminMetrics } from "../metrics/useAdminMetrics";
import Layout from "../components/Layout";
import Problem from "../components/Problem";

export default function Gateways() {
  const { gateways, error, loading, reload } = useAdminMetrics();

  return (
    <Layout>
      <h1>Gateways</h1>
      <p className="lede">
        Each row is the last successful configuration snapshot refresh age for that instance, in seconds. This is not process liveness.
      </p>
      <button type="button" onClick={reload}>Refresh</button>
      <Problem error={error} />
      {!loading && !error && gateways.length === 0 ? (
        <p>No gateway has published a snapshot age.</p>
      ) : null}
      {gateways.length > 0 ? (
        <div className="table-wrap">
          <table>
            <thead>
              <tr>
                <th>Instance</th>
                <th>Snapshot age (seconds)</th>
              </tr>
            </thead>
            <tbody>
              {gateways.map((row) => (
                <tr key={row.instanceId}>
                  <td className="mono">{row.instanceId}</td>
                  <td>{row.snapshotAgeSeconds}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      ) : null}
    </Layout>
  );
}
