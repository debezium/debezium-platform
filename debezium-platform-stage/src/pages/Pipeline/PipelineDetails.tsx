/* eslint-disable @typescript-eslint/no-explicit-any */
import * as React from "react";
import {
  Alert,
  Button,
  EmptyState,
  Icon,
  Label,
  LabelColor,
  PageSection,
  Spinner,
  Tab,
  TabContent,
  TabContentBody,
  Tabs,
  TabTitleText,
  Tooltip,
} from "@patternfly/react-core";
import { useNavigate, useParams } from "react-router-dom";
import { useEffect, useState } from "react";
import { fetchData } from "../../apis/apis";
import { isNotFoundError, requestErrorMessage } from "../../apis/client";
import { mutationErrorMessage, useUpdateResource } from "src/apis";
import { Pipeline, PipelineStatus, Transform } from "../../apis/types";

import { buildPipelineRestartPayload } from "@utils/pipelineUtils";
import { POLLING } from "@utils/pollingConfig";
import { useVisibilityPolling } from "../../hooks/useVisibilityPolling";

import "./PipelineDetails.css";
import PipelineLog from "./PipelineLog";
import PipelineOverview from "./PipelineOverview";
import { PipelineDesignerEdit } from "./PipelineDesignerEdit";
import { useTranslation } from 'react-i18next';
import PipelineAction from "./PipelineAction";
import PipelineMonitoring from "./PipelineMonitoring";
import PipelineSnapshots from "./PipelineSnapshots";
import { isSnapshotActive } from "./snapshotModel";
import {
  SnapshotProgressProvider,
  useSnapshotProgressState,
} from "./useSnapshotProgress";
import {
  getEnabledPipelineTabs,
  isPipelineTabEnabled,
} from "@support/featureFlag";
import { PageHeader } from "@patternfly/react-component-groups";
import { useNotification } from "../../appLayout/AppNotificationContext";
import { PermissionDenied } from "../../auth/SessionScreens";
import { useHasPermission } from "../../auth/PermissionButton";
import { InfoAltIcon, RhUiPathIcon, RhUiPauseCircleIcon, RhUiRunningIcon } from "@patternfly/react-icons";
import ApiError from "../../components/ApiError";
import { ResourceMissing } from "../../components/ResourceMissing";
import { NotFound } from "../NotFound/NotFound";
import { isNumericId } from "../../utils/helpers";
import { pipelinePath } from "../../apis/endpoints";

const PIPELINE_STATUS_CONFIG: Record<PipelineStatus, { color: LabelColor; labelKey: string; tooltipKey: string }> = {
  FAILED: { color: LabelColor.red, labelKey: "statusMessage:pipelineStatus.failed", tooltipKey: "pipeline:pipelineFailureMsg" },
  DEPLOYING: { color: LabelColor.yellow, labelKey: "statusMessage:pipelineStatus.deploying", tooltipKey: "pipeline:pipelineDeployingMsg" },
  RUNNING: { color: LabelColor.green, labelKey: "statusMessage:pipelineStatus.running", tooltipKey: "pipeline:pipelineRunningMsg" },
};

const EMPTY_TRANSFORMS: Transform[] = [];
const EMPTY_LOG_LEVELS: Record<string, string> = {};

const PipelineDetails: React.FunctionComponent = () => {
  const { pipelineId, detailsTab } = useParams<{
    pipelineId: string;
    detailsTab: string;
  }>();
  const { t } = useTranslation();
  const canLogs = useHasPermission("pipeline:logs");
  const canMonitor = useHasPermission("monitoring:read");
  const canOperate = useHasPermission("pipeline:operate");
  const canWrite = useHasPermission("pipeline:write");
  const permissionTip = (permission: string, allowed: boolean) =>
    allowed ? undefined : (
      <Tooltip content={t("auth.requiresPermission", { permission })} />
    );
  const navigate = useNavigate();
  const { addNotification } = useNotification();
  const updatePipeline = useUpdateResource();

  const validTabs = React.useMemo(() => getEnabledPipelineTabs(), []);
  const snapshotsEnabled = isPipelineTabEnabled("snapshots");

  const [activeTabKey, setActiveTabKey] = React.useState(() => {
    const initialTab = detailsTab || "overview";
    return isPipelineTabEnabled(initialTab) ? initialTab : "overview";
  });

  const [pipeline, setPipeline] = useState<Pipeline>();
  const [isFetchLoading, setIsFetchLoading] = useState<boolean>(true);
  const [isRestarting, setIsRestarting] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [missing, setMissing] = useState(false);
  const [fetchedPipelineId, setFetchedPipelineId] = useState(pipelineId);
  const [syncedDetailsTab, setSyncedDetailsTab] = useState(detailsTab);

  if (detailsTab !== syncedDetailsTab) {
    setSyncedDetailsTab(detailsTab);
    if (detailsTab && validTabs.includes(detailsTab)) {
      setActiveTabKey(detailsTab);
    }
  }

  if (pipelineId !== fetchedPipelineId) {
    setFetchedPipelineId(pipelineId);
    setIsFetchLoading(true);
    setPipeline(undefined);
    setError(null);
    setMissing(false);
  }

  useEffect(() => {
    if (
      detailsTab &&
      pipelineId &&
      !isPipelineTabEnabled(detailsTab)
    ) {
      navigate(`/pipeline/${pipelineId}/overview`, { replace: true });
    }
  }, [detailsTab, pipelineId, navigate]);

  useEffect(() => {
    let cancelled = false;

    const loadPipeline = async () => {
      if (!isNumericId(pipelineId)) {
        return;
      }
      try {
        const pipelineData = await fetchData<Pipeline>(pipelinePath(pipelineId));
        if (cancelled) {
          return;
        }
        setError(null);
        setMissing(false);
        setPipeline(pipelineData);
      } catch (error) {
        if (cancelled) {
          return;
        }
        setPipeline(undefined);
        if (isNotFoundError(error)) {
          setMissing(true);
          setError(null);
        } else {
          setMissing(false);
          setError(requestErrorMessage(error));
        }
      }
      setIsFetchLoading(false);
    };

    void loadPipeline();

    return () => {
      cancelled = true;
    };
  }, [pipelineId]);

  const refreshPipeline = React.useCallback(async () => {
    try {
      setError(null);
      setPipeline(await fetchData<Pipeline>(pipelinePath(pipelineId)));
    } catch {
      return;
    }
  }, [pipelineId]);

  // Skip until the first load succeeds, and pause on Edit so in-progress form
  // state is not competing with a full refetch. Pauses when the browser tab is hidden.
  useVisibilityPolling(
    POLLING.pipelineStatus,
    () => { void refreshPipeline(); },
    !!pipeline && activeTabKey !== "edit"
  );

  // Stabilize the sub-objects so PipelineDesignerEdit's useEffect deps don't
  const stablePipelineSource = React.useMemo(
    () => pipeline?.source,
    // eslint-disable-next-line react-hooks/exhaustive-deps
    [JSON.stringify(pipeline?.source)]
  );
  const stablePipelineDestination = React.useMemo(
    () => pipeline?.destination,
    // eslint-disable-next-line react-hooks/exhaustive-deps
    [JSON.stringify(pipeline?.destination)]
  );
  const stableTransforms = React.useMemo(
    () => pipeline?.transforms,
    // eslint-disable-next-line react-hooks/exhaustive-deps
    [JSON.stringify(pipeline?.transforms)]
  );
  const stableLogLevels = React.useMemo(
    () => pipeline?.logLevels,
    // eslint-disable-next-line react-hooks/exhaustive-deps
    [JSON.stringify(pipeline?.logLevels)]
  );

  const onRestartHandler = async () => {
    if (!pipeline) {
      return;
    }

    setIsRestarting(true);
    try {
      await updatePipeline.mutateAsync({
        url: pipelinePath(pipeline.id),
        payload: buildPipelineRestartPayload(pipeline),
        resource: "pipelines",
      });
      setIsRestarting(false);
      addNotification(
        "success",
        t("statusMessage:restart.successTitle"),
        t("statusMessage:restart.successDescription", {
          val: `${t("pipeline")} ${pipeline.name}`,
        })
      );
      void refreshPipeline();
    } catch (error) {
      setIsRestarting(false);
      addNotification(
        "danger",
        t("statusMessage:restart.failedTitle"),
        t("statusMessage:restart.failedDescription", {
          val: `${t("pipeline")} ${pipeline.name}: ${mutationErrorMessage(error)}`,
        })
      );
    }
  };

  const handleTabClick = (_event: any, tabIndex: string | number) => {
    const selectedTab = tabIndex as string;
    if (selectedTab === activeTabKey) {
      return;
    }
    setActiveTabKey(selectedTab);
    requestAnimationFrame(() => {
      navigate(`/pipeline/${pipelineId}/${selectedTab}`);
    });
  };

  const overviewTabTitle = React.useMemo(
    () => <TabTitleText>{t("pipeline:tabs.overview")}</TabTitleText>,
    [t]
  );
  const snapshotsTabTitle = React.useMemo(
    () => <SnapshotsTabTitle />,
    []
  );
  const actionTabTitle = React.useMemo(
    () => <TabTitleText>{t("pipeline:tabs.action")}</TabTitleText>,
    [t]
  );
  const monitoringTabTitle = React.useMemo(
    () => <TabTitleText>{t("pipeline:tabs.monitoring")}</TabTitleText>,
    [t]
  );
  const logsTabTitle = React.useMemo(
    () => <TabTitleText>{t("pipeline:tabs.log")}</TabTitleText>,
    [t]
  );
  const editTabTitle = React.useMemo(
    () => <TabTitleText>{t("pipeline:tabs.edit")}</TabTitleText>,
    [t]
  );

  if (!isNumericId(pipelineId)) {
    return <NotFound />;
  }

  if (missing) {
    return <ResourceMissing resource="pipeline" resourceId={pipelineId || ""} />;
  }

  if (isFetchLoading) {
    return (
      <PageSection isWidthLimited>
        <EmptyState
          headingLevel="h4"
          icon={Spinner}
        />
      </PageSection>
    );
  }

  if (error) {
    return (
      <PageSection isWidthLimited>
        <ApiError
          errorType="large"
          errorMsg={error}
          secondaryActions={
            <Button variant="link" onClick={() => navigate("/pipeline")}>
              {t("goTo", { val: t("pipeline") })}
            </Button>
          }
        />
      </PageSection>
    );
  }

  const statusConfig = pipeline?.status ? PIPELINE_STATUS_CONFIG[pipeline.status] : null;

  return (
    <SnapshotProgressProvider pipelineId={snapshotsEnabled && canMonitor ? pipelineId : undefined}>
      <>
        <PageHeader
          title={pipeline?.name}
          subtitle={pipeline?.description}
          label={
            statusConfig ? (
              <Label color={statusConfig.color}>
                {t(statusConfig.labelKey)}
              </Label>
            ) : ""
          }
          icon={<Icon size="2xl" className="custom-header_icon" isInProgress={pipeline === undefined} >
            <RhUiPathIcon />
          </Icon>}
          actionMenu={
            pipeline?.status === "FAILED" ? (
              <Button
                variant="primary"
                isLoading={isRestarting}
                isDisabled={isRestarting}
                onClick={() => void onRestartHandler()}
              >
                {t("pipeline:userActions.restart")}
              </Button>
            ) : undefined
          }
        />
        {pipeline?.status === "FAILED" && pipeline.errorMessage && (
          <PageSection
            isWidthLimited
            padding={{ default: "noPadding" }}
            style={{
              paddingInlineStart: "var(--pf-v6-c-page__main-section--PaddingInlineStart)",
              paddingInlineEnd: "var(--pf-v6-c-page__main-section--PaddingInlineEnd)",
            }}
          >
            <Alert
              isExpandable
              customIcon={<InfoAltIcon />}
              variant="danger"
              title={t("pipeline:pipelineFailureMsg")}
            >
              <p>{pipeline.errorMessage}</p>
            </Alert>
          </PageSection>
        )}
        <PageSection type="tabs" isWidthLimited>
          <Tabs
            activeKey={activeTabKey}
            onSelect={handleTabClick}
            usePageInsets
            id="pipeline-details-tabs"
          >
            <Tab
              eventKey={"overview"}
              title={overviewTabTitle}
              tabContentId={`tabContent${"overview"}`}
            />
            {isPipelineTabEnabled("monitoring") && (
              <Tab
                eventKey={"monitoring"}
                title={monitoringTabTitle}
                tabContentId={`tabContent${"monitoring"}`}
                isDisabled={pipeline?.status === "FAILED" && canMonitor}
                isAriaDisabled={!canMonitor}
                tooltip={permissionTip("monitoring:read", canMonitor)}
              />
            )}
            {isPipelineTabEnabled("logs") && (
              <Tab
                eventKey={"logs"}
                title={logsTabTitle}
                tabContentId={`tabContent${"logs"}`}
                isAriaDisabled={!canLogs}
                tooltip={permissionTip("pipeline:logs", canLogs)}
              />
            )}
            {isPipelineTabEnabled("snapshots") && (
              <Tab
                eventKey={"snapshots"}
                title={snapshotsTabTitle}
                tabContentId={`tabContent${"snapshots"}`}
                isAriaDisabled={!canMonitor}
                tooltip={permissionTip("monitoring:read", canMonitor)}
              />
            )}
            {isPipelineTabEnabled("action") && (
              <Tab
                eventKey={"action"}
                title={actionTabTitle}
                tabContentId={`tabContent${"action"}`}
                isDisabled={pipeline?.status === "FAILED" && canOperate}
                isAriaDisabled={!canOperate}
                tooltip={permissionTip("pipeline:operate", canOperate)}
              />
            )}
            <Tab
              eventKey={"edit"}
              title={editTabTitle}
              tabContentId={`tabContent${"edit"}`}
              isAriaDisabled={!canWrite}
              tooltip={permissionTip("pipeline:write", canWrite)}
            />

          </Tabs>
        </PageSection>
        <PageSection isWidthLimited isFilled>
          <TabContent
            key={"overview"}
            eventKey={"overview"}
            id={`tabContent${"overview"}`}
            activeKey={activeTabKey}
            hidden={"overview" !== activeTabKey}
          >
            <TabContentBody>
              {pipeline && (
                <PipelineOverview
                  pipelineId={pipelineId || ""}
                  activeTabKey={activeTabKey}
                  pipeline={pipeline}
                />
              )}
            </TabContentBody>
          </TabContent>
          {isPipelineTabEnabled("snapshots") && canMonitor && (
            <TabContent
              key={"snapshots"}
              eventKey={"snapshots"}
              id={`tabContent${"snapshots"}`}
              activeKey={activeTabKey}
              hidden={"snapshots" !== activeTabKey}
            >
              <TabContentBody>
                <PipelineSnapshots
                  pipelineId={pipelineId || ""}
                  activeTabKey={activeTabKey}
                />
              </TabContentBody>
            </TabContent>
          )}
          {isPipelineTabEnabled("logs") && canLogs && (
            <TabContent
              key={"logs"}
              eventKey={"logs"}
              id={`tabContent${"logs"}`}
              activeKey={activeTabKey}
              hidden={"logs" !== activeTabKey}
            >
              <TabContentBody>
                <PipelineLog
                  activeTabKey={activeTabKey}
                  pipelineId={pipelineId}
                  pipelineName={pipeline?.name || ""}
                />
              </TabContentBody>
            </TabContent>
          )}
          {canWrite && (
          <TabContent
            key={"edit"}
            eventKey={"edit"}
            id={`tabContent${"edit"}`}
            activeKey={activeTabKey}
            hidden={"edit" !== activeTabKey}
            className="pipeline-details__tab-error"
          >
            <TabContentBody className="pipeline-details__tab-error">
              {pipeline?.id && stablePipelineSource && stablePipelineDestination && (
                <PipelineDesignerEdit
                  pipelineSource={stablePipelineSource}
                  pipelineDestination={stablePipelineDestination}
                  transforms={stableTransforms ?? EMPTY_TRANSFORMS}
                  name={pipeline.name}
                  desc={pipeline.description || ""}
                  definedLogLevel={pipeline.logLevel}
                  definedLogLevels={stableLogLevels ?? EMPTY_LOG_LEVELS}
                  pipelineId={pipeline.id}
                />
              )}
            </TabContentBody>
          </TabContent>
          )}
          {isPipelineTabEnabled("action") && canOperate && (
            <TabContent
              key={"action"}
              eventKey={"action"}
              id={`tabContent${"action"}`}
              activeKey={activeTabKey}
              hidden={"action" !== activeTabKey}
            >
              <TabContentBody>
                <PipelineAction pipelineId={pipelineId} sourceId={pipeline?.source.id} activeTabKey={activeTabKey} />
              </TabContentBody>
            </TabContent>
          )}
          {isPipelineTabEnabled("monitoring") && canMonitor && (
            <TabContent
              key={"monitoring"}
              eventKey={"monitoring"}
              id={`tabContent${"monitoring"}`}
              activeKey={activeTabKey}
              hidden={"monitoring" !== activeTabKey}
            >
              <TabContentBody>
                <PipelineMonitoring pipelineName={pipeline?.name || ""} activeTabKey={activeTabKey} />
              </TabContentBody>
            </TabContent>
          )}
          {activeTabKey === "logs" && !canLogs && <PermissionDenied permission="pipeline:logs" />}
          {activeTabKey === "snapshots" && !canMonitor && <PermissionDenied permission="monitoring:read" />}
          {activeTabKey === "monitoring" && !canMonitor && <PermissionDenied permission="monitoring:read" />}
          {activeTabKey === "action" && !canOperate && <PermissionDenied permission="pipeline:operate" />}
          {activeTabKey === "edit" && !canWrite && <PermissionDenied permission="pipeline:write" />}
        </PageSection>
      </>
    </SnapshotProgressProvider>
  );
};

const SnapshotsTabTitle: React.FC = () => {
  const { t } = useTranslation();
  const { progress } = useSnapshotProgressState();
  const snapshotStatus = progress?.status;

  return (
    <TabTitleText>
      <span className="snapshot-tab-title">
        {t("pipeline:tabs.snapshots")}
        {isSnapshotActive(snapshotStatus) && (
          <Tooltip content={snapshotStatus === "PAUSED" ? t("pipeline:snapshots.paused") : t("pipeline:snapshots.running")}>
            <Label
            className="snapshot-tab-title-label"
            color={snapshotStatus === "PAUSED" ? LabelColor.orange : LabelColor.blue}
            icon={ snapshotStatus === "PAUSED" ? <RhUiPauseCircleIcon /> : <RhUiRunningIcon />}
          >
          </Label>
          </Tooltip>
          
        )}
      </span>
    </TabTitleText>
  );
};

export { PipelineDetails };
