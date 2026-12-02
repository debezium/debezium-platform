/* eslint-disable @typescript-eslint/no-explicit-any */
type RuntimeEnv = {
  CONDUCTOR_URL?: string;
  OIDC_ISSUER?: string;
  OIDC_CLIENT_ID?: string;
};

const normalize = (url: string) => url.trim().replace(/\/+$/, "");

const runtimeEnv = (): RuntimeEnv => {
  const env = (window as any).__ENV__ as RuntimeEnv | undefined;
  return env ?? {};
};

const read = (runtimeValue: string | undefined, buildValue: string | undefined): string => {
  const runtime = runtimeValue?.trim();
  if (runtime) return runtime;
  return buildValue?.trim() ?? "";
};

export const getBackendUrl = () => {
  const runtime = runtimeEnv().CONDUCTOR_URL;
  if (runtime) return normalize(runtime);
  return normalize(import.meta.env.CONDUCTOR_URL || "http://localhost:8080");
};

/** Empty when the UI should stay signed-out, which is the default. */
export const getOidcIssuer = (): string =>
  normalize(read(runtimeEnv().OIDC_ISSUER, import.meta.env.OIDC_ISSUER));

export const getOidcClientId = (): string =>
  read(runtimeEnv().OIDC_CLIENT_ID, import.meta.env.OIDC_CLIENT_ID);

export const isOidcConfigured = (): boolean =>
  getOidcIssuer().length > 0 && getOidcClientId().length > 0;
