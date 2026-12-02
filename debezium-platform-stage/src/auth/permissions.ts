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

/** Read permission for a route, plus `catalog:read` for descriptor catalogs. */
export const permissionsForRoute = (route: IAppRoute): string[] => {
  const read = READ_PERMISSION[route.navSection];
  const permissions = read ? [read] : [];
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
