import { describe, expect, it } from "vitest";
import { vaultInUse, vaultUsageCount } from "./vaultUsage";

describe("vaultUsageCount", () => {
  it("counts sources, destinations and transforms together", () => {
    expect(
      vaultUsageCount({
        sources: [{ id: 1, name: "a" }],
        destinations: [{ id: 2, name: "b" }],
        transforms: [
          { id: 3, name: "c" },
          { id: 4, name: "d" },
        ],
      })
    ).toBe(4);
  });

  it("counts a connection that refers to the vault directly", () => {
    expect(
      vaultUsageCount({
        sources: [],
        destinations: [],
        transforms: [],
        connections: [{ id: 5, name: "orders-db" }],
      })
    ).toBe(1);
  });

  it("is zero for a vault nothing refers to, and for an answer without usedBy", () => {
    expect(vaultUsageCount({ sources: [], destinations: [], transforms: [] })).toBe(0);
    expect(vaultUsageCount(undefined)).toBe(0);
    expect(vaultUsageCount(null)).toBe(0);
  });
});

describe("vaultInUse", () => {
  const nothing = { sources: [], destinations: [], transforms: [] };

  it("is true when a source, destination or transform refers to the vault", () => {
    expect(vaultInUse({ ...nothing, destinations: [{ id: 2, name: "b" }] })).toBe(true);
  });

  it("is true when only a connection refers to the vault", () => {
    expect(vaultInUse({ ...nothing, connections: [{ id: 5, name: "orders-db" }] })).toBe(true);
  });

  it("is true when only the settings of the platform refer to it", () => {
    expect(vaultInUse({ ...nothing, platformSettings: true })).toBe(true);
  });

  it("is false when nothing refers to it, and for a conductor that does not say", () => {
    expect(vaultInUse({ ...nothing, platformSettings: false })).toBe(false);
    expect(vaultInUse(nothing)).toBe(false);
    expect(vaultInUse(undefined)).toBe(false);
  });
});
