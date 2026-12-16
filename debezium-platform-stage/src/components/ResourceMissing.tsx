import { PageSection } from "@patternfly/react-core";
import { MissingPage } from "@patternfly/react-component-groups";
import { useTranslation } from "react-i18next";

type RESOURCE_NAMES = [
  "source",
  "destination",
  "transform",
  "connection",
  "pipeline",
  "alertRule",
];

export type MissingResourceName = ( RESOURCE_NAMES)[number];

/** A valid route whose record is gone. Unknown routes use NotFound instead. */
export const ResourceMissing = ({ resource, resourceId }: { resource: MissingResourceName, resourceId: string }) => {
  const { t } = useTranslation();
  const name = t(`missingResource.names.${resource}`);

  return (
    <PageSection isFilled>
      <MissingPage
        titleText={t("missingResource.title", { resource: name })}
        bodyText={t("missingResource.body", { resource: name , resourceId: resourceId })}
        toHomePageText={t("missingResource.home")}
        toHomePageUrl="/"
      />
    </PageSection>
  );
};
