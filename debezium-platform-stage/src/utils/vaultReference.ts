import { ApiRequestError } from "../apis/client";

/**
 * A vault name is part of every reference to it (`${vault::<name>/<key>}`) and of the
 * settings a pipeline is deployed with, so it is limited to lower-case letters, digits and
 * dashes, and starts and ends with a letter or a digit, like a Kubernetes name. Same rule
 * as the conductor. Underscores and capitals are out because the settings travel as
 * environment variables, where `prod-db` and `prod_db`, or `Kafka` and `kafka`, would
 * become the same name.
 */
export const VAULT_NAME_PATTERN = /^[a-z0-9]([a-z0-9-]*[a-z0-9])?$/;

export const isValidVaultName = (name: string): boolean =>
  VAULT_NAME_PATTERN.test(name);

/** The expression a configuration value holds in place of a secret. */
export const vaultReference = (vault: string, key: string): string =>
  `\${vault::${vault}/${key}}`;

/** One reference the catalog offers: a key of a registered vault. */
export type VaultReferenceOption = {
  vault: string;
  key: string;
  reference: string;
};

/**
 * The reference being typed at the caret, if there is one: the place of the last `${` before
 * the caret and the text typed after it. A `}` between the two means that expression is
 * finished, and there is nothing to complete.
 */
export const openReferenceAt = (
  value: string,
  caret: number
): { start: number; typed: string } | undefined => {
  const before = value.slice(0, caret);
  const start = before.lastIndexOf("${");
  if (start < 0 || before.includes("}", start)) {
    return undefined;
  }
  return { start, typed: before.slice(start + 2) };
};

/**
 * Whether a reference fits what was typed after `${`. The whole expression can be typed
 * (`vault::ecom`), or any part of the vault name or of the key (`pass`). Case is ignored.
 */
export const matchesTypedReference = (option: VaultReferenceOption, typed: string): boolean => {
  const text = typed.toLowerCase();
  const name = `${option.vault}/${option.key}`.toLowerCase();
  return `vault::${name}`.startsWith(text) || name.includes(text);
};

/**
 * The value once a reference is chosen: it takes the place of what was typed from `${` to the
 * caret, and the rest of the value stays. When the expression already has its closing brace
 * after the caret (`${kaf|}`), the reference takes the place of that end too: it brings its
 * own brace. `caret` is where the caret goes, after the reference.
 */
export const completeReference = (
  value: string,
  start: number,
  caret: number,
  reference: string
): { value: string; caret: number } => {
  const rest = value.slice(caret);
  const close = rest.indexOf("}");
  // A brace that closes a later expression, or an object, is not the end of this one.
  const end = close >= 0 && !rest.slice(0, close).includes("{") ? close + 1 : 0;
  return {
    value: value.slice(0, start) + reference + rest.slice(end),
    caret: start + reference.length,
  };
};

/**
 * What the conductor answers, as the `errorType` of a validation, when a connection takes
 * credentials from a vault and it could not read them: it is not set up to read the secret
 * store itself, or the store refused. Nothing was tried against the system the connection
 * points to, so the answer says nothing about the connection, and the connection can be
 * saved: a pipeline reads its credentials with an identity of its own.
 */
export const CREDENTIALS_NOT_READ = "CREDENTIALS_NOT_READ";

/**
 * The reason the conductor gives when it could not read the credentials it needed to list
 * the collections of a connection, or `undefined` for any other failure. It answers that
 * case, and no other one on that request, with a conflict.
 */
export const credentialsNotReadReason = (error: unknown): string | undefined =>
  error instanceof ApiRequestError && error.status === 409 ? error.message : undefined;
