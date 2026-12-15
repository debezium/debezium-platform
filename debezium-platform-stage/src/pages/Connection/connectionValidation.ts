import type { TFunction } from "i18next";
import { CREDENTIALS_NOT_READ } from "@utils/vaultReference";
import type { NotificationProps } from "../../appLayout/AppNotificationContext";

export type ConnectionValidationResult = {
  valid?: boolean;
  errorType?: string;
  message?: string;
};

type AddNotification = (
  variant: NotificationProps["variant"],
  title: string,
  description: string
) => void;

export const validationAllowsSave = (
  result: unknown,
  addNotification: AddNotification,
  t: TFunction
): boolean => {
  const validation = result as ConnectionValidationResult | undefined;
  if (validation?.valid === false && validation.errorType === CREDENTIALS_NOT_READ) {
    addNotification(
      "info",
      t("connection:vaultReference.notValidatedTitle"),
      t("connection:vaultReference.notValidatedDescription", { reason: validation.message })
    );
    return true;
  }
  if (validation?.valid === false) {
    addNotification(
      "danger",
      "Connection validation failed",
      `${validation.errorType}: ${validation.message}`
    );
    return false;
  }
  addNotification("success", "Validation successful", "Connection validated successfully.");
  return true;
};
