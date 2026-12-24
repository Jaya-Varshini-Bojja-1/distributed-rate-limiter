import { describe, expect, it } from "vitest";

import { decisionShares, formatShare } from "./decisionShares";

describe("decisionShares", () => {
  it("returns null when no allow or deny has been counted", () => {
    expect(decisionShares(0, 0)).toBeNull();
  });

  it("uses only allow and deny", () => {
    expect(decisionShares(4, 2)).toEqual({
      allowedShare: 4 / 6,
      deniedShare: 2 / 6,
      counted: 6,
    });
    expect(decisionShares(3, 0).allowedShare).toBe(1);
    expect(decisionShares(0, 5).deniedShare).toBe(1);
  });

  it("rounds every displayed percentage to one decimal place", () => {
    const shares = decisionShares(4, 2);
    expect(formatShare(shares.allowedShare)).toBe("66.7%");
    expect(formatShare(shares.deniedShare)).toBe("33.3%");
    expect(formatShare(1)).toBe("100.0%");
  });
});
