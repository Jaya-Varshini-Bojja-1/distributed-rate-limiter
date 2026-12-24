import { useEffect, useState } from "react";

import { adminRequest } from "../api/client";
import Layout from "../components/Layout";
import Problem from "../components/Problem";

const emptyPlan = {
  code: "",
  name: "",
  description: "",
  capacity: "20",
  refillTokens: "100",
  refillPeriodSeconds: "60",
};

export default function Plans() {
  const [plans, setPlans] = useState([]);
  const [draft, setDraft] = useState(emptyPlan);
  const [editing, setEditing] = useState(null);
  const [error, setError] = useState(null);

  async function load() {
    setPlans(await adminRequest("/api/v1/admin/plans"));
  }

  useEffect(() => {
    load().catch(setError);
  }, []);

  function updateDraft(event) {
    setDraft({ ...draft, [event.target.name]: event.target.value });
  }

  async function onCreate(event) {
    event.preventDefault();
    setError(null);
    try {
      await adminRequest("/api/v1/admin/plans", {
        method: "POST",
        body: {
          code: draft.code.trim(),
          name: draft.name.trim(),
          description: draft.description.trim() || null,
          defaultPolicy: {
            capacity: Number(draft.capacity),
            refillTokens: Number(draft.refillTokens),
            refillPeriodSeconds: Number(draft.refillPeriodSeconds),
          },
        },
      });
      setDraft(emptyPlan);
      await load();
    } catch (createError) {
      setError(createError);
    }
  }

  async function onSave(event) {
    event.preventDefault();
    setError(null);
    try {
      await adminRequest(`/api/v1/admin/plans/${editing.id}`, {
        method: "PATCH",
        body: {
          name: editing.name.trim(),
          description: editing.description,
        },
      });
      setEditing(null);
      await load();
    } catch (saveError) {
      setError(saveError);
    }
  }

  async function onDelete(plan) {
    setError(null);
    try {
      await adminRequest(`/api/v1/admin/plans/${plan.id}`, { method: "DELETE" });
      await load();
    } catch (deleteError) {
      setError(deleteError);
    }
  }

  return (
    <Layout>
      <h1>Plans</h1>
      <Problem error={error} />
      <form className="grid" onSubmit={onCreate}>
        <label>
          Code
          <input name="code" value={draft.code} onChange={updateDraft} required />
        </label>
        <label>
          Name
          <input name="name" value={draft.name} onChange={updateDraft} required />
        </label>
        <label>
          Description
          <input name="description" value={draft.description} onChange={updateDraft} />
        </label>
        <label>
          Default capacity
          <input name="capacity" value={draft.capacity} onChange={updateDraft} required />
        </label>
        <label>
          Default refill tokens
          <input name="refillTokens" value={draft.refillTokens} onChange={updateDraft} required />
        </label>
        <label>
          Default period seconds
          <input
            name="refillPeriodSeconds"
            value={draft.refillPeriodSeconds}
            onChange={updateDraft}
            required
          />
        </label>
        <button type="submit">Create plan</button>
      </form>
      <div className="table-wrap">
        <table>
          <thead>
            <tr>
              <th>Code</th>
              <th>Name</th>
              <th>Description</th>
              <th></th>
            </tr>
          </thead>
          <tbody>
            {plans.map((plan) => (
              <tr key={plan.id}>
                <td className="mono">{plan.code}</td>
                <td>{plan.name}</td>
                <td>{plan.description}</td>
                <td className="actions">
                  <a href={`/plans/${plan.id}/policies`}>Policies</a>
                  <button type="button" onClick={() => setEditing({ ...plan })}>
                    Edit
                  </button>
                  <button type="button" className="danger" onClick={() => onDelete(plan)}>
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
          <h2>Edit {editing.code}</h2>
          <label>
            Name
            <input
              name="name"
              value={editing.name}
              onChange={(event) => setEditing({ ...editing, name: event.target.value })}
              required
            />
          </label>
          <label>
            Description
            <input
              name="description"
              value={editing.description || ""}
              onChange={(event) => setEditing({ ...editing, description: event.target.value })}
            />
          </label>
          <button type="submit">Save plan</button>
        </form>
      ) : null}
    </Layout>
  );
}
