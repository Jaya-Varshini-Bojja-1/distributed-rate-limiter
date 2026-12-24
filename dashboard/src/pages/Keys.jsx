import { useEffect, useState } from "react";

import { adminRequest } from "../api/client";
import Layout from "../components/Layout";
import Problem from "../components/Problem";

export default function Keys({ clientId }) {
  const [client, setClient] = useState(null);
  const [keys, setKeys] = useState([]);
  const [label, setLabel] = useState("");
  const [secret, setSecret] = useState(null);
  const [error, setError] = useState(null);

  async function load() {
    const [clientBody, keyList] = await Promise.all([
      adminRequest(`/api/v1/admin/clients/${clientId}`),
      adminRequest(`/api/v1/admin/clients/${clientId}/api-keys`),
    ]);
    setClient(clientBody);
    setKeys(keyList);
  }

  useEffect(() => {
    load().catch(setError);
  }, [clientId]);

  async function onCreate(event) {
    event.preventDefault();
    setError(null);
    try {
      const created = await adminRequest(`/api/v1/admin/clients/${clientId}/api-keys`, {
        method: "POST",
        body: { label: label.trim() || null },
      });
      setSecret(created.apiKey);
      setLabel("");
      await load();
    } catch (createError) {
      setError(createError);
    }
  }

  async function onRevoke(key) {
    setError(null);
    try {
      await adminRequest(`/api/v1/admin/clients/${clientId}/api-keys/${key.id}/revoke`, {
        method: "POST",
      });
      await load();
    } catch (revokeError) {
      setError(revokeError);
    }
  }

  return (
    <Layout>
      <h1>API keys{client ? ` for ${client.name}` : ""}</h1>
      <p>
        <a href="/clients">Back to clients</a>
      </p>
      <Problem error={error} />
      {secret ? (
        <div className="secret" role="status">
          <p>Copy this key now. It is shown once and is not saved in this browser.</p>
          <code>{secret}</code>
        </div>
      ) : null}
      <form className="grid" onSubmit={onCreate}>
        <label>
          Label
          <input name="label" value={label} onChange={(event) => setLabel(event.target.value)} />
        </label>
        <button type="submit">Create key</button>
      </form>
      <div className="table-wrap">
        <table>
          <thead>
            <tr>
              <th>Label</th>
              <th>Prefix</th>
              <th>Created</th>
              <th>Revoked</th>
              <th></th>
            </tr>
          </thead>
          <tbody>
            {keys.map((key) => (
              <tr key={key.id}>
                <td>{key.label}</td>
                <td className="mono">{key.keyPrefix}</td>
                <td>{key.createdAt}</td>
                <td>{key.revokedAt || ""}</td>
                <td>
                  <button
                    type="button"
                    className="danger"
                    disabled={Boolean(key.revokedAt)}
                    onClick={() => onRevoke(key)}
                  >
                    Revoke
                  </button>
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </Layout>
  );
}
