import { useCallback, useEffect, useState } from "react";

import { adminRequest } from "../api/client";

export function useAdminMetrics() {
  const [summary, setSummary] = useState(null);
  const [policies, setPolicies] = useState([]);
  const [gateways, setGateways] = useState([]);
  const [error, setError] = useState(null);
  const [loading, setLoading] = useState(true);
  const [generation, setGeneration] = useState(0);

  const reload = useCallback(() => {
    setGeneration((value) => value + 1);
  }, []);

  useEffect(() => {
    let cancelled = false;
    setLoading(true);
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
          setError(null);
        }
      })
      .catch((loadError) => {
        if (!cancelled) {
          setSummary(null);
          setPolicies([]);
          setGateways([]);
          setError(loadError);
        }
      })
      .finally(() => {
        if (!cancelled) {
          setLoading(false);
        }
      });
    return () => {
      cancelled = true;
    };
  }, [generation]);

  return { summary, policies, gateways, error, loading, reload };
}
