import * as React from "react";
import { useState } from "react";
import {
  Card,
  CardBody,
  Content,
  ContentVariants,
  Divider,
  EmptyState,
  PageSection,
  Spinner,
} from "@patternfly/react-core";
import { useNavigate, useParams } from "react-router-dom";
import { useTranslation } from "react-i18next";
import { useQuery } from "@tanstack/react-query";
import ApiError from "@components/ApiError";
import PageHeader from "@components/PageHeader";
import { vaultInUse } from "@utils/vaultUsage";
import { fetchData, useUpdateResource } from "src/apis";
import type { VaultEntry, VaultPayload, VaultSettings } from "src/apis/types";
import { vaultPath } from "../../apis/endpoints";
import { useNotification } from "../../appLayout/AppNotificationContext";
import StoreSettings from "./StoreSettings";
import VaultForm from "./VaultForm";
import { VaultGate } from "./VaultGate";
import type { VaultFormValues } from "./vaultFormModel";
import { vaultWriteErrorMessage } from "./vaultWriteError";

const toFormValues = (vault: VaultEntry): VaultFormValues => ({
  name: vault.name,
  description: vault.description ?? "",
  path: vault.path,
  designTimePath: vault.designTimePath ?? "",
  items: vault.items ?? [],
});

const EditVaultForm: React.FunctionComponent<{ settings: VaultSettings }> = ({ settings }) => {
  const { vaultId } = useParams<{ vaultId: string }>();
  const navigate = useNavigate();
  const { t } = useTranslation();
  const { addNotification } = useNotification();
  const { mutateAsync: updateVault, isPending } = useUpdateResource<VaultEntry>();
  const [submitError, setSubmitError] = useState<string | undefined>();

  const {
    data: vault,
    error,
    isLoading,
    refetch,
  } = useQuery<VaultEntry, Error>({
    // The "vault" prefix is what a save of any vault invalidates (see mutations.ts).
    queryKey: ["vault", vaultId],
    queryFn: () => fetchData<VaultEntry>(vaultPath(vaultId)),
    enabled: Boolean(vaultId),
    retry: false,
  });

  const handleSubmit = async (payload: VaultPayload) => {
    setSubmitError(undefined);
    try {
      const updated = await updateVault({ url: vaultPath(vaultId), payload, resource: "vaults" });
      addNotification(
        "success",
        t("vault:form.editSuccessTitle"),
        t("vault:form.editSuccessDescription", { name: updated?.name ?? payload.name })
      );
      navigate("/vaults");
    } catch (saveError) {
      setSubmitError(vaultWriteErrorMessage(saveError, t));
    }
  };

  let content: React.ReactNode;

  if (isLoading) {
    content = <EmptyState headingLevel="h4" icon={Spinner} />;
  } else if (error || !vault) {
    content = (
      <ApiError
        errorType="large"
        title={t("vault:form.loadFailedTitle")}
        errorMsg={error?.message}
        onRetry={() => void refetch()}
      />
    );
  } else {
    content = (
      <>
        <PageHeader
          title={t("vault:form.editTitle")}
          description={t("vault:form.editDescription")}
        />
        <PageSection>
          <Card>
            <CardBody>
              <Content component={ContentVariants.small}>{t("vault:settings.help")}</Content>
              <StoreSettings settings={settings} />
              <Divider className="pf-v6-u-my-md" />
              <VaultForm
                // Another vault starts a fresh form: the form reads its initial values once.
                key={vault.id}
                initialValues={toFormValues(vault)}
                nameLocked={vaultInUse(vault.usedBy)}
                submitLabel={t("vault:form.save")}
                isSubmitting={isPending}
                submitError={submitError}
                onSubmit={(payload) => void handleSubmit(payload)}
                onCancel={() => navigate("/vaults")}
              />
            </CardBody>
          </Card>
        </PageSection>
      </>
    );
  }

  return content;
};

const EditVault: React.FunctionComponent = () => (
  <VaultGate>{(settings) => <EditVaultForm settings={settings} />}</VaultGate>
);

export { EditVault };
