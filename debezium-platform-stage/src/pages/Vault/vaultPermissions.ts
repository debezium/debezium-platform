import { ApiRequestError } from "src/apis";

/** The conductor's permissions for the vault catalog (DDD-79 names). */
export const VAULT_READ_PERMISSION = "vault:read";
export const VAULT_WRITE_PERMISSION = "vault:write";

/** True when the conductor refused a request for a missing permission. */
export const isForbidden = (error: unknown): boolean =>
  error instanceof ApiRequestError && error.status === 403;
