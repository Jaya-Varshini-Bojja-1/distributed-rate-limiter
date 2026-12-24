import { useEffect, useState } from "react";

import { adminRequest } from "../api/client";
import Layout from "../components/Layout";
import Problem from "../components/Problem";

const METHODS = ["ANY", "GET", "HEAD", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"];

const emptyPolicy = {
  pathPattern: "/",
  httpMethod: "GET",
  capacity: "10",
  refillTokens: "10",
  refillPeriodSeconds: "60",
  enabled: true,
};

export default function Policies({ planId }) {
  const [policies, setPolicies] = useState([]);
  const [draft, setDraft] = useState(emptyPolicy);
  const [editing, setEditing] = useState(null);
  const [error, setError] = useState(null);

  async function load() {
    setPolicies(await adminRequest(`/api/v1/admin/plans/${planId}/policies`));
  }

  useEffect(() => {
    load().catch(setError);
  }, [planId]);

  function updateDraft(event) {
    const value = event.target.type === "checkbox" ? event.target.checked : event.target.value;
    setDraft({ ...draft, [event.target.name]: value });
  }

  function bodyFrom(source, includeVersion) {
    const body = {
      pathPattern: source.pathPattern.trim(),
      httpMethod: source.httpMethod,
      capacity: Number(source.capacity),
      refillTokens: Number(source.refillTokens),
      refillPeriodSeconds: Number(source.refillPeriodSeconds),
      enabled: Boolean(source.enabled),
    };
    if (includeVersion) {
      body.version = source.version;
    }
    return body;
  }

  async function onCreate(event) {
    event.preventDefault();
    setError(null);
    try {
      await adminRequest(`/api/v1/admin/plans/${planId}/policies`, {
        method: "POST",
        body: bodyFrom(draft, false),
      });
      setDraft(emptyPolicy);
      await load();
    } catch (createError) {
      setError(createError);
    }
  }

  async function onSave(event) {
    event.preventDefault();
    setError(null);
    try {
      await adminRequest(`/api/v1/admin/plans/${planId}/policies/${editing.id}`, {
        method: "PUT",
        body: bodyFrom(editing, true),
      });
      setEditing(null);
      await load();
    } catch (saveError) {
      setError(saveError);
      if (saveError.code === "POLICY_VERSION_CONFLICT") {
        load().catch(() => {});
      }
    }
  }

  async function onDelete(policy) {
    setError(null);
    try {
      await adminRequest(`/api/v1/admin/plans/${planId}/policies/${policy.id}`, {
        method: "DELETE",
      });
      await load();
    } catch (deleteError) {
      setError(deleteError);
    }
  }

  return (
    <Layout>
      <h1>Policies</h1>
      <p>
        <a href="/plans">Back to plans</a>
      </p>
      <Problem error={error} />
      <form className="grid" onSubmit={onCreate}>
        <PolicyFields source={draft} onChange={updateDraft} />
        <button type="submit">Create policy</button>
      </form>
      <div className="table-wrap">
        <table>
          <thead>
            <tr>
              <th>Path</th>
              <th>Method</th>
              <th>Capacity</th>
              <th>Refill</th>
              <th>Period</th>
              <th>Enabled</th>
              <th>Version</th>
              <th></th>
            </tr>
          </thead>
          <tbody>
            {policies.map((policy) => (
              <tr key={policy.id}>
                <td className="mono">{policy.pathPattern}</td>
                <td>{policy.httpMethod}</td>
                <td>{policy.capacity}</td>
                <td>{policy.refillTokens}</td>
                <td>{policy.refillPeriodSeconds}</td>
                <td>{policy.enabled ? "yes" : "no"}</td>
                <td>{policy.version}</td>
                <td className="actions">
                  {policy.isDefault ? <span className="tag">Default</span> : null}
                  <button type="button" onClick={() => setEditing({ ...policy })}>
                    Edit
                  </button>
                  <button
                    type="button"
                    className="danger"
                    disabled={policy.isDefault}
                    onClick={() => onDelete(policy)}
                  >
                    Delete
                  </button>
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
      {editing ? (
        <form className="grid" onSubmit={onSave}>
          <h2>Edit policy</h2>
          <PolicyFields
            source={editing}
            locked={editing.isDefault}
            onChange={(event) => {
              const value = event.target.type === "checkbox" ? event.target.checked : event.target.value;
              setEditing({ ...editing, [event.target.name]: value });
            }}
          />
          <label>
            Version
            <input name="version" value={editing.version} readOnly />
          </label>
          <button type="submit">Save policy</button>
        </form>
      ) : null}
    </Layout>
  );
}

function PolicyFields({ source, onChange, locked = false }) {
  return (
    <>
      <label>
        Path
        <input
          name="pathPattern"
          value={source.pathPattern}
          onChange={onChange}
          readOnly={locked}
          required
        />
      </label>
      <label>
        Method
        <select name="httpMethod" value={source.httpMethod} onChange={onChange} disabled={locked}>
          {METHODS.map((method) => (
            <option key={method} value={method}>
              {method}
            </option>
          ))}
        </select>
      </label>
      <label>
        Capacity
        <input name="capacity" value={source.capacity} onChange={onChange} required />
      </label>
      <label>
        Refill tokens
        <input name="refillTokens" value={source.refillTokens} onChange={onChange} required />
      </label>
      <label>
        Period seconds
        <input
          name="refillPeriodSeconds"
          value={source.refillPeriodSeconds}
          onChange={onChange}
          required
        />
      </label>
      <label className="check">
        <input
          name="enabled"
          type="checkbox"
          checked={Boolean(source.enabled)}
          onChange={onChange}
          disabled={locked}
        />
        Enabled
      </label>
    </>
  );
}
