import * as React from "react";
import {
  Button,
  Content,
  ContentVariants,
  EmptyState,
  EmptyStateBody,
  EmptyStateFooter,
  EmptyStateVariant,
  PageSection,
} from "@patternfly/react-core";
import { useNavigate } from "react-router-dom";
import { useTranslation } from "react-i18next";
import { NotFoundIcon } from "@patternfly/react-component-groups";
import { TimesCircleIcon } from "@patternfly/react-icons";
// import { useDocumentTitle } from '../../utils/useDocumentTitle';

const NotFound: React.FunctionComponent = () => {
  const navigate = useNavigate();
  const { t } = useTranslation();

  const navigateTo = (url: string) => {
    navigate(url);
  };

  return (
    <PageSection>
      <EmptyState
        variant={EmptyStateVariant.full}
        titleText={
          <>
            <TimesCircleIcon /> {t("pageNotFound.title")}
          </>
        }
        headingLevel="h4"
        icon={NotFoundIcon}
      >
        <EmptyStateBody>
          <>
            <Content component="p">{t("pageNotFound.body")}</Content>
            <Content component={ContentVariants.small}>
              {t("pageNotFound.hint")}
            </Content>
          </>
        </EmptyStateBody>
        <EmptyStateFooter>
          <Button onClick={() => navigateTo("/")}>{t("pageNotFound.home")}</Button>
        </EmptyStateFooter>
      </EmptyState>
    </PageSection>
  );
};

export { NotFound };
