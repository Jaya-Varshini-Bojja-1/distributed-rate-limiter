import { commands, recordedRun, scripts } from "../metrics/loadTestCatalog";
import Layout from "../components/Layout";

export default function LoadTests() {
  return (
    <Layout>
      <h1>Load testing</h1>
      <p className="lede">This page does not start a test and does not accept a secret.</p>
      <p className="lede">{recordedRun.note}</p>
      <h2>Recorded {recordedRun.date} {recordedRun.environment} run</h2>
      <ul className="panel">
        <li>{recordedRun.burst}</li>
        <li>{recordedRun.denyStorm}</li>
        <li>{recordedRun.upstream}</li>
        <li>{recordedRun.failOpen}</li>
        <li>{recordedRun.latency}</li>
      </ul>
      <h2>Scripts</h2>
      <div className="table-wrap">
        <table>
          <thead>
            <tr>
              <th>Script</th>
              <th>Environment names</th>
              <th>Configuration</th>
            </tr>
          </thead>
          <tbody>
            {scripts.map((script) => (
              <tr key={script.file}>
                <td className="mono">{script.file}</td>
                <td className="mono">{script.needs}</td>
                <td>{script.configuration}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
      <h2>Commands</h2>
      <ul className="commands">
        {commands.map((command) => (
          <li key={command}><code>{command}</code></li>
        ))}
      </ul>
      <p>
        run-fail-open.sh stops Redis on the host and starts it again. The dashboard does not run that script.
      </p>
    </Layout>
  );
}
