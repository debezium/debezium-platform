import * as React from "react";
import {
  DescriptionList,
  DescriptionListDescription,
  DescriptionListGroup,
  DescriptionListTerm,
} from "@patternfly/react-core";
import { useTranslation } from "react-i18next";
import type { VaultSettings } from "src/apis/types";

/** What every vault shares. An administrator needs it to write the secret store's side. */
const StoreSettings: React.FunctionComponent<{ settings: VaultSettings }> = ({ settings }) => {
  const { t } = useTranslation();
  const notSet = t("vault:settings.notSet");
  return (
    <DescriptionList isHorizontal isCompact columnModifier={{ default: "2Col" }}>
      <DescriptionListGroup>
        <DescriptionListTerm>{t("vault:settings.store")}</DescriptionListTerm>
        <DescriptionListDescription>{settings.address || notSet}</DescriptionListDescription>
      </DescriptionListGroup>
      <DescriptionListGroup>
        <DescriptionListTerm>{t("vault:settings.authRole")}</DescriptionListTerm>
        <DescriptionListDescription>{settings.authRole || notSet}</DescriptionListDescription>
      </DescriptionListGroup>
      <DescriptionListGroup>
        <DescriptionListTerm>{t("vault:settings.authMount")}</DescriptionListTerm>
        <DescriptionListDescription>{settings.authMount || notSet}</DescriptionListDescription>
      </DescriptionListGroup>
      <DescriptionListGroup>
        <DescriptionListTerm>{t("vault:settings.audience")}</DescriptionListTerm>
        <DescriptionListDescription>{settings.audience || notSet}</DescriptionListDescription>
      </DescriptionListGroup>
      <DescriptionListGroup>
        <DescriptionListTerm>{t("vault:settings.designTimeRole")}</DescriptionListTerm>
        <DescriptionListDescription>
          {settings.designTime?.enabled
            ? settings.designTime.authRole || notSet
            : t("vault:settings.designTimeOff")}
        </DescriptionListDescription>
      </DescriptionListGroup>
    </DescriptionList>
  );
};

export default StoreSettings;
