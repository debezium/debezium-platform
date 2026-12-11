import * as React from "react";
import { useState } from "react";
import { Card, CardBody, Content, ContentVariants, Divider, PageSection } from "@patternfly/react-core";
import { useNavigate } from "react-router-dom";
import { useTranslation } from "react-i18next";
import PageHeader from "@components/PageHeader";
import { useCreateResource } from "src/apis";
import type { VaultEntry, VaultPayload, VaultSettings } from "src/apis/types";
import { vaultsPath } from "../../apis/endpoints";
import { useNotification } from "../../appLayout/AppNotificationContext";
import StoreSettings from "./StoreSettings";
import VaultForm from "./VaultForm";
import { VaultGate } from "./VaultGate";
import { EMPTY_VAULT_FORM } from "./vaultFormModel";
import { vaultWriteErrorMessage } from "./vaultWriteError";

const CreateVaultForm: React.FunctionComponent<{ settings: VaultSettings }> = ({ settings }) => {
  const navigate = useNavigate();
  const { t } = useTranslation();
  const { addNotification } = useNotification();
  const { mutateAsync: createVault, isPending } = useCreateResource<VaultEntry>();
  const [submitError, setSubmitError] = useState<string | undefined>();

  const handleSubmit = async (payload: VaultPayload) => {
    setSubmitError(undefined);
    try {
      const created = await createVault({ url: vaultsPath(), payload, resource: "vaults" });
      addNotification(
        "success",
        t("vault:form.createSuccessTitle"),
        t("vault:form.createSuccessDescription", { name: created?.name ?? payload.name })
      );
      navigate("/vaults");
    } catch (error) {
      setSubmitError(vaultWriteErrorMessage(error, t));
    }
  };

  return (
    <>
      <PageHeader
        title={t("vault:form.createTitle")}
        description={t("vault:form.createDescription")}
      />
      <PageSection>
        <Card>
          <CardBody>
            <Content component={ContentVariants.small}>{t("vault:settings.help")}</Content>
            <StoreSettings settings={settings} />
            <Divider className="pf-v6-u-my-md" />
            <VaultForm
              initialValues={EMPTY_VAULT_FORM}
              submitLabel={t("vault:form.create")}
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
};

const CreateVault: React.FunctionComponent = () => (
  <VaultGate>{(settings) => <CreateVaultForm settings={settings} />}</VaultGate>
);

export { CreateVault };
