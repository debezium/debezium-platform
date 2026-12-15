import * as React from "react";
import { useState } from "react";
import {
  Button,
  Card,
  Content,
  ContentVariants,
  EmptyState,
  PageSection,
  SearchInput,
  Spinner,
  Toolbar,
  ToolbarContent,
  ToolbarGroup,
  ToolbarItem,
} from "@patternfly/react-core";
import { RhUiAddCircleIcon, RhUiLockIcon } from "@patternfly/react-icons";
import { useNavigate } from "react-router-dom";
import { useTranslation } from "react-i18next";
import _ from "lodash";
import ApiError from "@components/ApiError";
import EmptyStatus from "@components/EmptyStatus";
import PageHeader from "@components/PageHeader";
import VaultTable from "@components/VaultTable";
import { fetchData } from "src/apis";
import type { VaultEntry, VaultSettings } from "src/apis/types";
import { useResourceQuery } from "src/hooks/useResourceQuery";
import { vaultsPath } from "../../apis/endpoints";
import StoreSettings from "./StoreSettings";
import { Notice, VaultGate } from "./VaultGate";
import { isForbidden, VAULT_READ_PERMISSION, VAULT_WRITE_PERMISSION } from "./vaultPermissions";
import { PermissionButton } from "../../auth/PermissionButton";
import "./Vaults.css";

export interface IVaultsProps {
  sampleProp?: string;
}

const VaultList: React.FunctionComponent<{ settings: VaultSettings }> = ({ settings }) => {
  const navigate = useNavigate();
  const { t } = useTranslation();
  const [searchQuery, setSearchQuery] = useState<string>("");

  const {
    data: vaults = [],
    error,
    isLoading,
    retry,
  } = useResourceQuery<VaultEntry[], Error>("vaults", () =>
    fetchData<VaultEntry[]>(vaultsPath())
  );

  const searchResult = React.useMemo(() => {
    const query = searchQuery.trim().toLowerCase();
    const matching = query
      ? vaults.filter((vault) => vault.name.toLowerCase().includes(query))
      : vaults;
    return _.sortBy(matching, (vault) => vault.name.toLowerCase());
  }, [vaults, searchQuery]);

  const addVault = () => navigate("/vaults/create_vault");

  if (error) {
    if (isForbidden(error)) {
      return (
        <Notice
          title={t("vault:forbidden.title")}
          description={t("vault:forbidden.description", { permission: VAULT_READ_PERMISSION })}
        />
      );
    }
    return (
      <ApiError
        errorType="large"
        title={t("statusMessage:apis.connectionErrorTitle", { val: t("vault:page.title") })}
        description={t("statusMessage:apis.connectionErrorDescription")}
        onRetry={retry}
      />
    );
  }

  if (isLoading) {
    return <EmptyState headingLevel="h4" icon={Spinner} />;
  }

  if (vaults.length === 0) {
    return (
      <PageSection style={{ position: "relative", minHeight: "100%", overflow: "hidden" }} isFilled>
        <div className="vault_overlay">
          <EmptyStatus
            heading={t("vault:page.emptyStateTitle")}
            primaryMessage={t("vault:page.emptyStateDescription")}
            secondaryMessage=""
            icon={RhUiLockIcon as React.ComponentType<unknown>}
            primaryAction={
              <PermissionButton permission={VAULT_WRITE_PERMISSION} variant="primary" icon={<RhUiAddCircleIcon />} onClick={addVault}>
                {t("addButton", { val: t("vault:vault") })}
              </PermissionButton>
            }
            secondaryActions={
              <>
                <Button variant="link" onClick={() => navigate("/connections")}>
                  {t("goTo", { val: t("connection:connection") })}
                </Button>
                <Button variant="link" onClick={() => navigate("/source")}>
                  {t("source")}
                </Button>
                <Button variant="link" onClick={() => navigate("/destination")}>
                  {t("destination")}
                </Button>
              </>
            }
          />
        </div>
      </PageSection>
    );
  }

  return (
    <>
      <PageHeader title={t("vault:page.title")} description={t("vault:page.description")} />
      <PageSection>
        <Card className="transform-card">
          <Toolbar id="vault-toolbar" className="custom-toolbar" isSticky>
            <ToolbarContent>
              <ToolbarItem>
                <SearchInput
                  aria-label={t("vault:page.searchLabel")}
                  placeholder={t("vault:page.search")}
                  value={searchQuery}
                  onChange={(_event, value) => setSearchQuery(value)}
                  onClear={() => setSearchQuery("")}
                />
              </ToolbarItem>
              <ToolbarItem>
                <PermissionButton permission={VAULT_WRITE_PERMISSION} variant="primary" icon={<RhUiAddCircleIcon />} onClick={addVault}>
                  {t("addButton", { val: t("vault:vault") })}
                </PermissionButton>
              </ToolbarItem>
              <ToolbarGroup align={{ default: "alignEnd" }}>
                <ToolbarItem>
                  <Content component={ContentVariants.small}>
                    {searchQuery.trim().length > 0
                      ? `${searchResult.length} ${t("of")} ${vaults.length} ${t("items")}`
                      : `${vaults.length} ${t("items")}`}
                  </Content>
                </ToolbarItem>
              </ToolbarGroup>
            </ToolbarContent>
          </Toolbar>
          <PageSection hasBodyWrapper={false} padding={{ default: "padding" }}>
            <StoreSettings settings={settings} />
          </PageSection>
          <VaultTable data={searchResult} onClear={() => setSearchQuery("")} />
        </Card>
      </PageSection>
    </>
  );
};

const Vaults: React.FunctionComponent<IVaultsProps> = () => {
  return (
    <div
      style={{
        position: "relative",
        flex: 1,
        display: "flex",
        flexDirection: "column",
        maxHeight: "100%",
      }}
    >
      <VaultGate>{(settings) => <VaultList settings={settings} />}</VaultGate>
    </div>
  );
};

export { Vaults };
