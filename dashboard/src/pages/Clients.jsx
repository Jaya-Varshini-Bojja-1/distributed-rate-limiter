import { useEffect, useState } from "react";

import { adminRequest } from "../api/client";
import Layout from "../components/Layout";
import Problem from "../components/Problem";

export default function Clients() {
  const [plans, setPlans] = useState([]);
  const [page, setPage] = useState({ content: [], page: 0, totalPages: 0 });
  const [planId, setPlanId] = useState("");
  const [status, setStatus] = useState("");
  const [pageIndex, setPageIndex] = useState(0);
  const [draft, setDraft] = useState({ name: "", planId: "" });
  const [editing, setEditing] = useState(null);
  const [error, setError] = useState(null);

  async function load(nextPage = pageIndex) {
    const params = new URLSearchParams({ page: String(nextPage), size: "20" });
    if (planId) {
      params.set("planId", planId);
    }
    if (status) {
      params.set("status", status);
    }
    const [planList, clients] = await Promise.all([
      adminRequest("/api/v1/admin/plans"),
      adminRequest(`/api/v1/admin/clients?${params.toString()}`),
    ]);
    setPlans(planList);
    setPage(clients);
  }

  useEffect(() => {
    load(pageIndex).catch(setError);
  }, [pageIndex, planId, status]);

  async function onCreate(event) {
    event.preventDefault();
    setError(null);
    try {
      await adminRequest("/api/v1/admin/clients", {
        method: "POST",
        body: { name: draft.name.trim(), planId: Number(draft.planId) },
      });
      setDraft({ name: "", planId: "" });
      await load(pageIndex);
    } catch (createError) {
      setError(createError);
    }
  }

  async function onSave(event) {
    event.preventDefault();
    setError(null);
    try {
      await adminRequest(`/api/v1/admin/clients/${editing.id}`, {
        method: "PATCH",
        body: {
          name: editing.name.trim(),
          planId: Number(editing.planId),
          status: editing.status,
        },
      });
      setEditing(null);
      await load(pageIndex);
    } catch (saveError) {
      setError(saveError);
    }
  }

  return (
    <Layout>
      <h1>Clients</h1>
      <Problem error={error} />
      <form className="filters" onSubmit={(event) => event.preventDefault()}>
        <label>
          Plan
          <select value={planId} onChange={(event) => { setPageIndex(0); setPlanId(event.target.value); }}>
            <option value="">All</option>
            {plans.map((plan) => (
              <option key={plan.id} value={plan.id}>
                {plan.code}
              </option>
            ))}
          </select>
        </label>
        <label>
          Status
          <select value={status} onChange={(event) => { setPageIndex(0); setStatus(event.target.value); }}>
            <option value="">All</option>
            <option value="ACTIVE">ACTIVE</option>
            <option value="SUSPENDED">SUSPENDED</option>
          </select>
        </label>
      </form>
      <form className="grid" onSubmit={onCreate}>
        <label>
          Name
          <input
            name="name"
            value={draft.name}
            onChange={(event) => setDraft({ ...draft, name: event.target.value })}
            required
          />
        </label>
        <label>
          Plan
          <select
            name="planId"
            value={draft.planId}
            onChange={(event) => setDraft({ ...draft, planId: event.target.value })}
            required
          >
            <option value="">Select</option>
            {plans.map((plan) => (
              <option key={plan.id} value={plan.id}>
                {plan.code}
              </option>
            ))}
          </select>
        </label>
        <button type="submit">Create client</button>
      </form>
      <div className="table-wrap">
        <table>
          <thead>
            <tr>
              <th>Name</th>
              <th>Plan</th>
              <th>Status</th>
              <th></th>
            </tr>
          </thead>
          <tbody>
            {page.content.map((client) => (
              <tr key={client.id}>
                <td>{client.name}</td>
                <td className="mono">{plans.find((plan) => plan.id === client.planId)?.code || client.planId}</td>
                <td>
                  <span className={client.status === "SUSPENDED" ? "tag suspended" : "tag"}>
                    {client.status}
                  </span>
                </td>
                <td className="actions">
                  <a href={`/clients/${client.id}/keys`}>Keys</a>
                  <button type="button" onClick={() => setEditing({ ...client })}>
                    Edit
                  </button>
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
      <div className="pager">
        <button type="button" disabled={pageIndex <= 0} onClick={() => setPageIndex(pageIndex - 1)}>
          Previous
        </button>
        <span>
          Page {page.page + 1} of {Math.max(page.totalPages, 1)}
        </span>
        <button
          type="button"
          disabled={page.totalPages === 0 || pageIndex + 1 >= page.totalPages}
          onClick={() => setPageIndex(pageIndex + 1)}
        >
          Next
        </button>
      </div>
      {editing ? (
        <form className="grid" onSubmit={onSave}>
          <h2>Edit client</h2>
          <label>
            Name
            <input
              value={editing.name}
              onChange={(event) => setEditing({ ...editing, name: event.target.value })}
              required
            />
          </label>
          <label>
            Plan
            <select
              value={editing.planId}
              onChange={(event) => setEditing({ ...editing, planId: Number(event.target.value) })}
            >
              {plans.map((plan) => (
                <option key={plan.id} value={plan.id}>
                  {plan.code}
                </option>
              ))}
            </select>
          </label>
          <label>
            Status
            <select
              value={editing.status}
              onChange={(event) => setEditing({ ...editing, status: event.target.value })}
            >
              <option value="ACTIVE">ACTIVE</option>
              <option value="SUSPENDED">SUSPENDED</option>
            </select>
          </label>
          <button type="submit">Save client</button>
        </form>
      ) : null}
    </Layout>
  );
}
