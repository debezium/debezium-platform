import { Button, Tooltip, type ButtonProps } from "@patternfly/react-core";
import { useTranslation } from "react-i18next";
import { firstMissing, grantsAll } from "./permissions";
import { useIdentity } from "./identity";

export const useHeldPermissions = (): { iamEnabled: boolean; permissions: string[] } => {
  const identity = useIdentity();
  return { iamEnabled: identity.iamEnabled, permissions: identity.permissions };
};

export const useHasPermission = (permission: string | readonly string[]): boolean => {
  const { iamEnabled, permissions } = useHeldPermissions();
  if (!iamEnabled) return true;
  const required = typeof permission === "string" ? [permission] : permission;
  return grantsAll(permissions, required);
};

export const usePermissionReason = (permission: string | readonly string[]): string | undefined => {
  const { t } = useTranslation();
  const { iamEnabled, permissions } = useHeldPermissions();
  if (!iamEnabled) return undefined;
  const required = typeof permission === "string" ? [permission] : permission;
  const missing = firstMissing(permissions, required);
  return missing ? t("auth.requiresPermission", { permission: missing }) : undefined;
};

type PermissionButtonProps = ButtonProps & {
  permission: string | readonly string[];
};

/** A button that stays visible but does nothing when the permission is missing. */
export const PermissionButton = ({
  permission,
  isDisabled,
  onClick,
  ...props
}: PermissionButtonProps) => {
  const reason = usePermissionReason(permission);
  if (!reason) {
    return <Button isDisabled={isDisabled} onClick={onClick} {...props} />;
  }
  return (
    <Tooltip content={reason}>
      <span>
        <Button {...props} isDisabled onClick={(event) => event.preventDefault()} />
      </span>
    </Tooltip>
  );
};
