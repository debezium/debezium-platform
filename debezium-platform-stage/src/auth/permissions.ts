import type { IAppRoute } from "../route";

const READ_PERMISSION: Record<string, string> = {
  pipeline: "pipeline:read",
  source: "source:read",
  transform: "transform:read",
  destination: "destination:read",
  connections: "connection:read",
  alerts: "alert:read",
  vaults: "vault:read",
};

const WRITE_PERMISSION: Record<string, string> = {
  pipeline: "pipeline:write",
  source: "source:write",
  transform: "transform:write",
  destination: "destination:write",
  connections: "connection:write",
  alerts: "alert:write",
  vaults: "vault:write",
};

/** Routes that only exist to create something: catalogs, create_* pages and the pipeline designer. */
const CREATION_ROUTE = /\/(catalog|create_[^/]+|pipeline_designer)(\/|$)/;

/**
 * Read permission for a route. Creation flows also need the section's write
 * permission, so a read-only user cannot reach them through a direct URL, and
 * descriptor catalogs additionally need `catalog:read`.
 */
export const permissionsForRoute = (route: IAppRoute): string[] => {
  const read = READ_PERMISSION[route.navSection];
  const permissions = read ? [read] : [];
  const write = WRITE_PERMISSION[route.navSection];
  if (write && CREATION_ROUTE.test(route.path)) {
    permissions.push(write);
  }
  if (route.path.endsWith("/catalog")) {
    permissions.push("catalog:read");
  }
  return permissions;
};

export const grants = (permissions: readonly string[], permission: string): boolean =>
  permissions.includes("*") || permissions.includes(permission);

export const grantsAll = (held: readonly string[], required: readonly string[]): boolean =>
  required.every((permission) => grants(held, permission));

export const firstMissing = (
  held: readonly string[],
  required: readonly string[]
): string | undefined => required.find((permission) => !grants(held, permission));

/** Disable an action the caller cannot perform, and say which permission is missing. */
export const gateAction = <T extends object>(
  action: T,
  allowed: boolean,
  reason: string
): T => {
  if (allowed || ("isSeparator" in action && action.isSeparator)) return action;
  return {
    ...action,
    isDisabled: false,
    isAriaDisabled: true,
    tooltipProps: { content: reason },
  };
};
