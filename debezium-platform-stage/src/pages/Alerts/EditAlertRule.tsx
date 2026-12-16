import {
  ActionList,
  ActionListGroup,
  ActionListItem,
  Alert,
  Bullseye,
  Button,
  Card,
  CardBody,
  Icon,
  PageSection,
  Spinner,
} from "@patternfly/react-core";
import { PageHeader } from "@patternfly/react-component-groups";
import { PencilAltIcon, RhUiNotificationIcon, RhUiTaskIcon } from "@patternfly/react-icons";
import * as React from "react";
import { useNavigate, useParams, useSearchParams } from "react-router-dom";
import { useTranslation } from "react-i18next";
import { useQueryClient } from "@tanstack/react-query";
import { FeatureGate } from "@components/FeatureGate";
import { useNotification } from "../../appLayout/AppNotificationContext";
import {
  ALERT_CHANNELS_QUERY_KEY,
  ALERT_RULES_QUERY_KEY,
  fetchAlertChannels,
  fetchAlertRules,
  updateAlertRule,
} from "../../apis/alerts";
import { requestErrorMessage } from "../../apis/client";
import { PermissionButton } from "../../auth/PermissionButton";
import { useResourceQuery } from "../../hooks/useResourceQuery";
import { AlertRule, AlertRuleRequest, NotificationChannel } from "./alertsTypes";
import AlertRuleForm from "./AlertRuleForm";
import style from "../../styles/createConnector.module.css";
import { NotFound } from "../NotFound/NotFound";
import { ResourceMissing } from "../../components/ResourceMissing";
import { isNumericId } from "../../utils/helpers";

const EDIT_FORM_ID = "edit-alert-rule-form";

const EditAlertRule: React.FunctionComponent = () => {
  const { t } = useTranslation();
  const navigate = useNavigate();
  const queryClient = useQueryClient();
  const { addNotification } = useNotification();
  const { ruleId: ruleIdParam } = useParams<{ ruleId: string }>();
  const [searchParams] = useSearchParams();
  const initialState = searchParams.get("state") as "view" | "edit" | null;
  const [viewMode, setViewMode] = React.useState(initialState !== "edit");
  const [isSaving, setIsSaving] = React.useState(false);
  const [canSubmit, setCanSubmit] = React.useState(false);

  const {
    data: rules = [],
    isLoading: rulesLoading,
    isError: rulesError,
    error: rulesLoadError,
  } = useResourceQuery<AlertRule[], Error>(ALERT_RULES_QUERY_KEY, fetchAlertRules);
  const { data: channels = [] } = useResourceQuery<NotificationChannel[], Error>(
    ALERT_CHANNELS_QUERY_KEY,
    fetchAlertChannels
  );

  const ruleId = Number(ruleIdParam);
  const rule = rules.find((item) => item.id === ruleId);

  const handleSave = async (payload: AlertRuleRequest) => {
    if (!rule) return;
    setIsSaving(true);
    try {
      await updateAlertRule(rule.id, payload);
      addNotification(
        "success",
        "Save successful",
        `Rule "${payload.name}" updated successfully.`
      );
      await queryClient.invalidateQueries({
        queryKey: ALERT_RULES_QUERY_KEY
      });
      setViewMode(true);
    } catch (error) {
      addNotification(
        "danger",
        "Edit failed",
        `Failed to update "${payload.name}": ${requestErrorMessage(error)}`
      );
    }
    setIsSaving(false);
  };

  if (!isNumericId(ruleIdParam)) {
    return <NotFound />;
  }

  if (rulesLoading) {
    return (
      <FeatureGate flag="Alerts">
        <PageSection isFilled>
          <Bullseye>
            <Spinner size="lg" aria-label="Loading alert rule" />
          </Bullseye>
        </PageSection>
      </FeatureGate>
    );
  }

  if (rulesError) {
    return (
      <FeatureGate flag="Alerts">
        <PageSection isFilled>
          <Alert variant="danger" isInline title={t("alert:rule.loadError")}>
            {requestErrorMessage(rulesLoadError)}
          </Alert>
        </PageSection>
      </FeatureGate>
    );
  }

  if (!rule) {
    return (
      <FeatureGate flag="Alerts">
        <ResourceMissing resource="alertRule" resourceId={ruleIdParam || ""} />
      </FeatureGate>
    );
  }

  return (
    <FeatureGate flag="Alerts">
      {viewMode ? (
        <PageHeader
          title={rule.name}
          subtitle={rule.description || undefined}
          icon={
            <Icon size="2xl" className="custom-header_icon">
              <RhUiTaskIcon  />
            </Icon>
          }
          actionMenu={
            <PermissionButton
              permission="alert:write"
              variant="secondary"
              icon={<PencilAltIcon />}
              onClick={() => setViewMode(false)}
            >
              Edit
            </PermissionButton>
          }
        />
      ) : (
        <PageHeader
          title="Edit alert rule"
          subtitle="Update the threshold, severity, or notification channels for this rule."
          icon={
            <Icon size="2xl" className="custom-header_icon">
              <RhUiNotificationIcon />
            </Icon>
          }
        />
      )}
      <PageSection
        isWidthLimited
        isCenterAligned
        isFilled
        className={`customPageSection ${style.createConnector_pageSection}`}
      >
        <Card className="custom-card-body">
          <CardBody isFilled>
            <AlertRuleForm
              key={`${rule.id}-${viewMode ? "view" : "edit"}`}
              formId={EDIT_FORM_ID}
              rule={rule}
              existingRules={rules}
              channels={channels}
              viewMode={viewMode}
              isSaving={isSaving}
              onSave={handleSave}
              onGoToChannels={() => navigate("/alerts/channels")}
              onCanSubmitChange={setCanSubmit}
            />
          </CardBody>
        </Card>
      </PageSection>
      {!viewMode && (
        <PageSection className="pf-m-sticky-bottom" isFilled={false}>
          <ActionList>
            <ActionListGroup>
              <ActionListItem>
                <PermissionButton
                  permission="alert:write"
                  variant="primary"
                  type="submit"
                  form={EDIT_FORM_ID}
                  isDisabled={!canSubmit || isSaving}
                  isLoading={isSaving}
                >
                  Save changes
                </PermissionButton>
              </ActionListItem>
              <ActionListItem>
                <Button
                  variant="link"
                  isDisabled={isSaving}
                  onClick={() => setViewMode(true)}
                >
                  Cancel
                </Button>
              </ActionListItem>
            </ActionListGroup>
          </ActionList>
        </PageSection>
      )}
    </FeatureGate>
  );
};

export { EditAlertRule };
