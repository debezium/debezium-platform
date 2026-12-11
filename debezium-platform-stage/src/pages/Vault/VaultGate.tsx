import * as React from "react";
import {
  EmptyState,
  EmptyStateBody,
  EmptyStateVariant,
  PageSection,
  Spinner,
} from "@patternfly/react-core";
import { RhUiLockIcon } from "@patternfly/react-icons";
import { useTranslation } from "react-i18next";
import ApiError from "@components/ApiError";
import { FeatureGate } from "@components/FeatureGate";
import type { VaultSettings } from "src/apis/types";
import { useVaultSettings } from "src/hooks/useVaultSettings";
import { isForbidden, VAULT_READ_PERMISSION } from "./vaultPermissions";

/** A page-sized message: the feature is off, or the user may not read vaults. */
export const Notice: React.FunctionComponent<{ title: string; description: string }> = ({
  title,
  description,
}) => (
  <PageSection isFilled>
    <EmptyState
      headingLevel="h2"
      titleText={title}
      icon={RhUiLockIcon}
      variant={EmptyStateVariant.lg}
    >
      <EmptyStateBody>{description}</EmptyStateBody>
    </EmptyState>
  </PageSection>
);

interface IVaultGateProps {
  /** The page, drawn only when the platform resolves credentials from a secret store. */
  children: (settings: VaultSettings) => React.ReactNode;
}

/**
 * What the list, the add form and the edit form have in common: each asks the conductor
 * whether vaults are enabled before it shows anything, so that a page opened by its
 * address behaves like one reached from the list.
 */
export const VaultGate: React.FunctionComponent<IVaultGateProps> = ({ children }) => {
  const { t } = useTranslation();
  const { data: settings, error, isLoading, refetch } = useVaultSettings();

  let content: React.ReactNode;

  if (isLoading) {
    content = <EmptyState headingLevel="h4" icon={Spinner} />;
  } else if (error) {
    content = isForbidden(error) ? (
      <Notice
        title={t("vault:forbidden.title")}
        description={t("vault:forbidden.description", { permission: VAULT_READ_PERMISSION })}
      />
    ) : (
      <ApiError
        errorType="large"
        title={t("statusMessage:apis.connectionErrorTitle", { val: t("vault:page.title") })}
        description={t("statusMessage:apis.connectionErrorDescription")}
        onRetry={() => void refetch()}
      />
    );
  } else if (!settings?.enabled) {
    content = (
      <Notice title={t("vault:disabled.title")} description={t("vault:disabled.description")} />
    );
  } else {
    content = children(settings);
  }

  return <FeatureGate flag="Vault">{content}</FeatureGate>;
};
