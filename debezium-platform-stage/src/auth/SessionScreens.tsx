import {
  BackgroundImage,
  Bullseye,
  Button,
  EmptyState,
  EmptyStateActions,
  EmptyStateBody,
  EmptyStateFooter,
  PageSection,
  Spinner,
} from "@patternfly/react-core";
import pfBackground from "@patternfly/patternfly/assets/images/pf-background.svg";
import { LockIcon } from "@patternfly/react-icons";
import { useTranslation } from "react-i18next";
import { useNavigate } from "react-router-dom";
import { useIdentity } from "./identity";

export const SessionLoading = ({ label }: { label?: string }) => {
  const { t } = useTranslation();
  return (
    <Bullseye>
      <Spinner size="lg" aria-label={label ?? t("auth.loading")} />
    </Bullseye>
  );
};

const SessionState = ({
  title,
  body,
  primary,
  secondary,
  backdrop = false,
}: {
  title: string;
  body: string;
  primary?: { label: string; onClick: () => void };
  secondary?: { label: string; onClick: () => void };
  backdrop?: boolean;
}) => (
  <>
    {backdrop && <BackgroundImage src={pfBackground} />}
    <PageSection isFilled>
      <EmptyState headingLevel="h2" titleText={title} icon={LockIcon}>
        <EmptyStateBody>{body}</EmptyStateBody>
        {(primary || secondary) && (
          <EmptyStateFooter>
            {primary && (
              <Button variant="primary" onClick={primary.onClick}>
                {primary.label}
              </Button>
            )}
            {secondary && (
              <EmptyStateActions>
                <Button variant="link" onClick={secondary.onClick}>
                  {secondary.label}
                </Button>
              </EmptyStateActions>
            )}
          </EmptyStateFooter>
        )}
      </EmptyState>
    </PageSection>
  </>
);

export const NoAccess = () => {
  const { t } = useTranslation();
  const identity = useIdentity();
  const who = identity.email || identity.username || identity.displayName;
  return (
    <SessionState
      backdrop
      title={t("auth.noAccessTitle")}
      body={`${t("auth.noAccessBody", { identity: who })} ${t("auth.noAccessHint")}`}
      primary={
        identity.signOut
          ? { label: t("auth.signOut"), onClick: identity.signOut }
          : undefined
      }
    />
  );
};

export const PermissionDenied = ({ permission }: { permission: string }) => {
  const { t } = useTranslation();
  const identity = useIdentity();
  const navigate = useNavigate();
  return (
    <SessionState
      title={t("auth.deniedTitle")}
      body={t("auth.deniedBody", { permission })}
      primary={{ label: t("goToHome"), onClick: () => navigate("/") }}
      secondary={
        identity.signOut
          ? { label: t("auth.signOut"), onClick: identity.signOut }
          : undefined
      }
    />
  );
};

export const SessionMessage = ({
  title,
  body,
  onRetry,
  onSignOut,
}: {
  title: string;
  body: string;
  onRetry?: () => void;
  onSignOut?: () => void;
}) => {
  const { t } = useTranslation();
  return (
    <SessionState
      backdrop
      title={title}
      body={body}
      primary={onRetry ? { label: t("tryAgain"), onClick: onRetry } : undefined}
      secondary={onSignOut ? { label: t("auth.signOut"), onClick: onSignOut } : undefined}
    />
  );
};
