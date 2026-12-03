const RETURN_TO_KEY = "stage.oidc.returnTo";

/** A same-origin path the browser can be sent back to after the identity provider. */
export const safeReturnTo = (value: unknown): string | undefined => {
  const candidate =
    typeof value === "string"
      ? value
      : value && typeof value === "object" && "returnTo" in value
        ? (value as { returnTo?: unknown }).returnTo
        : undefined;

  if (typeof candidate !== "string") return undefined;
  if (!candidate.startsWith("/") || candidate.startsWith("//") || candidate.startsWith("/\\")) {
    return undefined;
  }
  if (candidate === "/callback" || candidate.startsWith("/callback?")) return undefined;
  return candidate;
};

export const rememberReturnTo = (path: string): void => {
  const safe = safeReturnTo(path);
  if (!safe) return;
  sessionStorage.setItem(RETURN_TO_KEY, safe);
};

export const consumeReturnTo = (): string => {
  const stored = safeReturnTo(sessionStorage.getItem(RETURN_TO_KEY));
  sessionStorage.removeItem(RETURN_TO_KEY);
  return stored ?? "/";
};
