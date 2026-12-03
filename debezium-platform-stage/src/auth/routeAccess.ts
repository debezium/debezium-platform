import { matchRoutes } from "react-router-dom";
import { isRouteGroup, routes, type IAppRoute } from "../route";
import { firstMissing, permissionsForRoute } from "./permissions";

const flatRoutes = (): IAppRoute[] =>
  routes.flatMap((route) => (isRouteGroup(route) ? route.routes : [route]));

/** The route React Router would render, so static paths beat a param of the same shape. */
export const matchingRoute = (pathname: string): IAppRoute | undefined => {
  const matches = matchRoutes(flatRoutes(), pathname);
  return matches?.[matches.length - 1]?.route;
};

export const permissionsForPath = (pathname: string): string[] => {
  const route = matchingRoute(pathname);
  return route ? permissionsForRoute(route) : [];
};

export const missingPermissionForPath = (
  pathname: string,
  held: readonly string[],
  iamEnabled: boolean
): string | undefined => {
  if (!iamEnabled) return undefined;
  return firstMissing(held, permissionsForPath(pathname));
};
