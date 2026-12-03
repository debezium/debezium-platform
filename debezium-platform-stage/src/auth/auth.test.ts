import { describe, expect, it } from "vitest";
import { permissionsForPath } from "./routeAccess";
import { gateAction, grants } from "./permissions";
import { consumeReturnTo, rememberReturnTo, safeReturnTo } from "./returnTo";

describe("permissions", () => {
  it("treats a star permission as every permission", () => {
    expect(grants(["*"], "vault:write")).toBe(true);
    expect(grants(["pipeline:read"], "pipeline:write")).toBe(false);
  });

  it("disables an action the caller cannot perform", () => {
    const action = gateAction(
      { title: "Edit", onClick: () => undefined },
      false,
      "Requires the pipeline:write permission. Contact your platform administrator."
    ) as {
      isAriaDisabled?: boolean;
      tooltipProps?: { content: string };
    };
    expect(action.isAriaDisabled).toBe(true);
    expect(action.tooltipProps?.content).toContain("pipeline:write");
  });

  it("leaves an allowed action alone", () => {
    const action = { title: "Edit", isDisabled: true };
    expect(gateAction(action, true, "unused")).toBe(action);
  });
});

describe("route permissions", () => {
  it("requires the section read permission, and catalog:read on catalog routes", () => {
    expect(permissionsForPath("/source")).toEqual(["source:read"]);
    expect(permissionsForPath("/source/catalog")).toEqual(["source:read", "catalog:read"]);
    expect(permissionsForPath("/source/12")).toEqual(["source:read"]);
    expect(permissionsForPath("/pipeline/pipeline_designer/create_pipeline")).toEqual(["pipeline:read"]);
    expect(permissionsForPath("/pipeline/4/logs")).toEqual(["pipeline:read"]);
    expect(permissionsForPath("/alerts/rules/create_rule")).toEqual(["alert:read"]);
    expect(permissionsForPath("/does-not-exist")).toEqual([]);
  });
});

describe("return path", () => {
  it("keeps an in-app path and drops anything that could leave the origin", () => {
    expect(safeReturnTo("/pipeline/4/logs?tab=1")).toBe("/pipeline/4/logs?tab=1");
    expect(safeReturnTo({ returnTo: "/source" })).toBe("/source");
    expect(safeReturnTo("https://evil.example")).toBeUndefined();
    expect(safeReturnTo("//evil.example")).toBeUndefined();
    expect(safeReturnTo("/callback?code=1")).toBeUndefined();
  });

  it("remembers a path for the callback and then forgets it", () => {
    rememberReturnTo("/destination");
    expect(consumeReturnTo()).toBe("/destination");
    expect(consumeReturnTo()).toBe("/");
  });
});
