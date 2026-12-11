import type { TFunction } from "i18next";
import { ApiRequestError, errorBodyMessage, requestErrorMessage } from "src/apis";
import { VAULT_WRITE_PERMISSION } from "./vaultPermissions";

/**
 * What to show when the conductor refuses to save a vault. A missing permission is
 * named; anything else is the conductor's own wording (a name already taken, a key
 * still in use by a source...), which says more than a generic failure would.
 *
 * A value the conductor does not accept (a key with a brace, for one) is answered with a
 * list of violations, which the shared save helpers do not read: the first one is read here.
 */
export const vaultWriteErrorMessage = (error: unknown, t: TFunction): string => {
  if (!(error instanceof ApiRequestError)) {
    return requestErrorMessage(error);
  }
  if (error.status === 403) {
    return t("vault:form.writeForbidden", { permission: VAULT_WRITE_PERMISSION });
  }
  return errorBodyMessage(error.body, ["violations"]) ?? requestErrorMessage(error);
};
