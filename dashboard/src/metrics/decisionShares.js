/**
 * Shares of counted allow and deny decisions. Fail-open is not part of the denominator.
 * Returns null when no allow or deny has been counted.
 */
export function decisionShares(allowed, denied) {
  const counted = allowed + denied;
  if (counted <= 0) {
    return null;
  }
  return {
    allowedShare: allowed / counted,
    deniedShare: denied / counted,
    counted,
  };
}

/** One decimal place for every displayed percentage. */
export function formatShare(share) {
  return `${(share * 100).toFixed(1)}%`;
}
