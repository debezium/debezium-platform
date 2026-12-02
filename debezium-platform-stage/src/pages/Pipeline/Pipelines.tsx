/* eslint-disable @typescript-eslint/no-unused-vars */
import * as React from "react";
import {
  Bullseye,
  Button,
  Card,
  Content,
  ContentVariants,
  EmptyState,
  EmptyStateActions,
  EmptyStateBody,
  EmptyStateFooter,
  EmptyStateVariant,
  Flex,
  FlexItem,
  Form,
  FormGroup,
  Label,
  LabelColor,
  MenuToggle,
  MenuToggleElement,
  Modal,
  ModalBody,
  ModalFooter,
  ModalHeader,
  PageSection,
  SearchInput,
  Select,
  SelectList,
  SelectOption,
  Spinner,
  TextInput,
  ToggleGroup,
  Toolbar,
  ToolbarContent,
  ToolbarGroup,
  ToolbarItem,
  Tooltip,
  Truncate,
} from "@patternfly/react-core";
import {
  FilterIcon,
  RhUiAddCircleIcon,
  RhUiPauseCircleIcon,
  RhUiRunningIcon,
  SearchIcon,
} from "@patternfly/react-icons";
import { useNavigate } from "react-router-dom";
import { fetchData, fetchFile } from "../../apis/apis";
import { requestErrorMessage } from "../../apis/client";
import {
  Connection,
  Destination,
  Pipeline,
  PipelineStatus,
  SnapshotState,
  SnapshotType,
  Source,
  TransformData,
} from "../../apis/types";
import {
  generatePropertiesContent,
  triggerPropertiesDownload,
} from "../../utils/generateServerConfig";
import { buildPipelineRestartPayload } from "@utils/pipelineUtils";
import {
  Table,
  Thead,
  Tr,
  Th,
  Tbody,
  Td,
  ActionsColumn,
  IAction,
} from "@patternfly/react-table";
import _, { debounce } from "lodash";
import { useResourceQuery } from "../../hooks/useResourceQuery";
import { gateAction } from "../../auth/permissions";
import { PermissionButton, useHasPermission, usePermissionReason } from "../../auth/PermissionButton";

import { ReactNode, useState } from "react";
import SourceField from "../../components/SourceField";
import DestinationField from "../../components/DestinationField";
import ApiError from "../../components/ApiError";
import { useNotification } from "../../appLayout/AppNotificationContext";
import { PipelineEmpty } from "./PipelineEmpty";
import { mutationErrorMessage, useDeleteData, useUpdateResource } from "src/apis";
import PageHeader from "@components/PageHeader";
import "./Pipelines.css";
import { Trans, useTranslation } from "react-i18next";
import { sourcePath, destinationPath, transformPath, connectionPath, pipelinesPath, pipelinePath, pipelineLogsPath } from "../../apis/endpoints";

export type DeleteInstance = {
  id: number;
  name: string;
};

export type ActionData = {
  id: number;
  name: string;
  status?: PipelineStatus
};

type StatusConfig = {
  color: LabelColor;
  labelKey: string;
  tooltipKey: string;
};

const STATUS_CONFIG: Record<PipelineStatus, StatusConfig> = {
  FAILED: {
    color: LabelColor.red,
    labelKey: "statusMessage:pipelineStatus.failed",
    tooltipKey: "pipeline:pipelineFailureMsg",
  },
  DEPLOYING: {
    color: LabelColor.yellow,
    labelKey: "statusMessage:pipelineStatus.deploying",
    tooltipKey: "pipeline:pipelineDeployingMsg",
  },
  RUNNING: {
    color: LabelColor.green,
    labelKey: "statusMessage:pipelineStatus.running",
    tooltipKey: "pipeline:pipelineRunningMsg",
  },
};

type PipelineStatusLabelProps = {
  status: PipelineStatus;
  onLabelClick: () => void;
};

type PipelineNameLinkProps = {
  name: string;
  onClick: () => void;
};

const PipelineNameLink: React.FC<PipelineNameLinkProps> = ({ name, onClick }) => {
  const triggerRef = React.useRef<HTMLButtonElement>(null);

  return (
    <Tooltip
      content={
        <div>
          <Trans
            i18nKey="pipeline:pipelinePage.viewDetailsFor"
            values={{ name }}
            components={[<span />, <b />]}
          />
          <br />
        </div>
      }
    >
      <Button
        ref={triggerRef}
        variant="link"
        isInline
        className="pipeline-name-link"
        onClick={onClick}
      >
        <Truncate
          className="pipeline-name-truncate"
          content={name}
          tooltipProps={{ trigger: "manual", isVisible: false, triggerRef }}
        />
      </Button>
    </Tooltip>
  );
};

const PipelineStatusLabel: React.FC<PipelineStatusLabelProps> = ({ status, onLabelClick }) => {
  const { t } = useTranslation();
  const { color, labelKey, tooltipKey } = STATUS_CONFIG[status];
  return (
    <Tooltip
      aria="none"
      aria-live="polite"
      exitDelay={100}
      flipBehavior="flip"
      content={t(tooltipKey)}
    >
      <Label color={color} onClick={status === "FAILED" ? onLabelClick : undefined}>
        {t(labelKey)}
      </Label>
    </Tooltip>
  );
};

const isSnapshotActive = (
  type?: SnapshotType | null,
  status?: SnapshotState | null
): boolean => {
  if (!type || !status) {
    return false;
  }
  if (type === "INITIAL") {
    return status === "RUNNING";
  }
  if (type === "INCREMENTAL") {
    return status === "RUNNING" || status === "PAUSED";
  }
  return false;
};

type SnapshotStatusLabelProps = {
  type: SnapshotType;
  status: SnapshotState;
  onLabelClick: () => void;
};

const SnapshotStatusLabel: React.FC<SnapshotStatusLabelProps> = ({
  type,
  status,
  onLabelClick,
}) => {
  const { t } = useTranslation();
  const isRunning = status === "RUNNING";
  const typeLabel =
    type === "INITIAL"
      ? t("pipeline:snapshots.typeInitialShort")
      : t("pipeline:snapshots.typeIncrementalShort");
  const statusLabel = isRunning
    ? t("pipeline:snapshots.running")
    : t("pipeline:snapshots.paused");
  const labelText = `${typeLabel} ${statusLabel}`;
  return (
    <Tooltip
      aria="none"
      aria-live="polite"
      exitDelay={100}
      flipBehavior="flip"
      content={labelText}
    >
      <Label
        className="snapshot-status-badge"
        color={isRunning ? LabelColor.blue : LabelColor.orange}
        icon={isRunning ? <RhUiRunningIcon /> : <RhUiPauseCircleIcon />}
        isCompact
        isClickable
        render={({ className, content, componentRef }) => (
          <button
            type="button"
            className={className}
            ref={componentRef}
            onClick={onLabelClick}
            aria-label={labelText}
            style={{ borderRadius: "50%" }}
          >
            {content}
          </button>
        )}
      />
    </Tooltip>
  );
};

const Pipelines: React.FunctionComponent = () => {
  const navigate = useNavigate();
  const { t } = useTranslation();
  const canWrite = useHasPermission("pipeline:write");
  const canOperate = useHasPermission("pipeline:operate");
  const canLogs = useHasPermission("pipeline:logs");
  const canMonitor = useHasPermission("monitoring:read");
  const writeReason = usePermissionReason("pipeline:write") ?? "";
  const operateReason = usePermissionReason("pipeline:operate") ?? "";
  const logsReason = usePermissionReason("pipeline:logs") ?? "";
  const monitorReason = usePermissionReason("monitoring:read") ?? "";

  const navigateTo = (url: string) => {
    navigate(url);
  };

  const { addNotification } = useNotification();

  const [isLogLoading, setIsLogLoading] = useState<boolean>(false);
  const [isExportLoading, setIsExportLoading] = useState<boolean>(false);

  const [isOpen, setIsOpen] = useState<boolean>(false);
  const [deleteInstance, setDeleteInstance] = useState<DeleteInstance>({
    id: 0,
    name: "",
  });
  const [deleteInstanceName, setDeleteInstanceName] = useState<string>("");
  const [isLoading, setIsLoading] = useState(false);

  type FilterField = "name" | "source" | "destination";

  const FILTER_OPTIONS: { value: FilterField; label: string }[] = [
    { value: "name", label: "Name" },
    { value: "source", label: "Source" },
    { value: "destination", label: "Destination" },
  ];

  const getFilterValue = (pipeline: Pipeline, field: FilterField): string => {
    if (field === "source") return pipeline.source.name;
    if (field === "destination") return pipeline.destination.name;
    return pipeline.name;
  };

  const [searchQuery, setSearchQuery] = useState<string>("");
  const [filterField, setFilterField] = useState<FilterField>("name");
  const [isFilterSelectOpen, setIsFilterSelectOpen] = useState<boolean>(false);

  const {
    data: pipelinesList = [],
    error: pipelinesError,
    isLoading: pipelinesLoading,
    refetch: refetchPipelines,
    retry: retryResource,
  } = useResourceQuery<Pipeline[], Error>(
    "pipelines",
    () => fetchData<Pipeline[]>(pipelinesPath())
  );

  const [restartingPipelineId, setRestartingPipelineId] = useState<number | null>(
    null
  );

  // Compute filtered results based on search query and filter field
  const searchResult = React.useMemo(() => {
    if (searchQuery.length === 0) {
      return pipelinesList;
    }
    return _.filter(pipelinesList, (o) =>
      getFilterValue(o, filterField).toLowerCase().includes(searchQuery.toLowerCase())
    );
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [searchQuery, filterField, pipelinesList]);

  const onClear = () => {
    onSearch?.("");
  };

  const onFilterFieldSelect = React.useCallback(
    (_event: React.MouseEvent<Element, MouseEvent> | undefined, value: string | number | undefined) => {
      setFilterField((value as FilterField) ?? "name");
      setIsFilterSelectOpen(false);
      onClear();
    },
    // eslint-disable-next-line react-hooks/exhaustive-deps
    []
  );

  const logAction = (): ReactNode => {
    return isLogLoading ? (
      <>{t("downloading")}</>
    ) : (
      <>{t("pipeline:userActions.download")}</>
    );
  };

  const downloadLogFile = async (pipelineId: string, pipelineName: string) => {
    setIsLogLoading(true);
    // Fetch the file as a Blob
    const response = await fetchFile(
      pipelineLogsPath(pipelineId)
    );
    if ("error" in response) {
      addNotification(
        "danger",
        `Download Failed log for ${pipelineName}`,
        `Failed to download logs: ${response.error}`
      );
    } else {
      // Create a URL for the Blob
      const url = window.URL.createObjectURL(response);
      // Create a link element and click it to trigger the download
      const a = document.createElement("a");
      a.href = url;
      a.download = "pipeline.log";
      document.body.appendChild(a);
      a.click();
      // Clean up
      window.URL.revokeObjectURL(url);
      document.body.removeChild(a);
    }

    setIsLogLoading(false);
  };

  const exportServerConfig = async (pipeline: Pipeline) => {
    setIsExportLoading(true);
    try {
      let source: Source;
      let dest: Destination;
      try {
        [source, dest] = await Promise.all([
          fetchData<Source>(sourcePath(pipeline.source.id)),
          fetchData<Destination>(destinationPath(pipeline.destination.id)),
        ]);
      } catch (error) {
        addNotification(
          "danger",
          `Export failed for ${pipeline.name}`,
          `Failed to fetch pipeline resources: ${requestErrorMessage(error)}`
        );
        return;
      }

      const resolvedTransforms = (
        await Promise.all(
          pipeline.transforms.map(async (transform) => {
            try {
              return await fetchData<TransformData>(transformPath(transform.id));
            } catch {
              return null;
            }
          })
        )
      ).filter((transform): transform is TransformData => transform != null);

      const sourceConn = source.connection?.id
        ? await fetchData<Connection>(connectionPath(source.connection.id)).catch(() => null)
        : null;
      const destConn = dest.connection?.id
        ? await fetchData<Connection>(connectionPath(dest.connection.id)).catch(() => null)
        : null;

      const content = generatePropertiesContent(
        pipeline.name,
        source,
        sourceConn,
        dest,
        destConn,
        resolvedTransforms
      );
      triggerPropertiesDownload(`${pipeline.name}.properties`, content);
    } catch {
      addNotification(
        "danger",
        `Export failed for ${pipeline.name}`,
        t("pipeline:userActions.exportServerConfigError")
      );
    } finally {
      setIsExportLoading(false);
    }
  };

  const updatePipeline = useUpdateResource();

  const { mutate: deleteData } = useDeleteData({
    resource: "pipelines",
    onSuccess: () => {
      modalToggle(false);
      setIsLoading(false);
      addNotification(
        "success",
        `Delete successful`,
        `Pipeline deleted successfully`
      );
    },
    onError: (error) => {
      modalToggle(false);
      setIsLoading(false);
      addNotification(
        "danger",
        `Delete failed`,
        `Failed to delete pipeline: ${error}`
      );
    },
  });

  const handleDelete = async (id: number) => {
    setIsLoading(true);
    const url = pipelinePath(id);
    deleteData(url);
  };

  const debouncedSetSearchQuery = React.useMemo(
    () => debounce((value: string) => {
      setSearchQuery(value);
    }, 500),
    []
  );

  React.useEffect(() => {
    return () => {
      debouncedSetSearchQuery.cancel();
    };
  }, [debouncedSetSearchQuery]);

  const onSearch = React.useCallback(
    (value: string) => {
      debouncedSetSearchQuery(value);
    },
    [debouncedSetSearchQuery]
  );

  const onPipelineClick = (id: number) => () => {
    navigateTo(`/pipeline/${id}/overview`);
  };

  const modalToggle = (toggleValue: boolean) => {
    setDeleteInstanceName("");
    setIsOpen(toggleValue);
  };

  const onOverviewHandler = (id: number, _name: string) => {
    navigateTo(`/pipeline/${id}/overview`);
  };

  const onLogViewHandler = (id: number, _name: string) => {
    navigateTo(`/pipeline/${id}/logs`);
  };

  const onActionHandler = (id: number, _name: string) => {
    navigateTo(`/pipeline/${id}/action`);
  };

  const onMonitoringHandler = (id: number, _name: string) => {
    navigateTo(`/pipeline/${id}/monitoring`);
  };

  const onDeleteHandler = (id: number, name: string) => {
    setIsOpen(true);
    setDeleteInstance({ id: id, name: name });
  };

  const onEditHandler = (id: number, _name: string) => {
    navigateTo(`/pipeline/${id}/edit`);
  };

  const onLogDownloadHandler = (id: number, name: string) => {
    downloadLogFile("" + id, name);
  };

  const onExportServerConfigHandler = (pipeline: Pipeline) => {
    void exportServerConfig(pipeline);
  };

  const onRestartHandler = async (pipeline: Pipeline) => {
    setRestartingPipelineId(pipeline.id);
    try {
      await updatePipeline.mutateAsync({
        url: pipelinePath(pipeline.id),
        payload: buildPipelineRestartPayload(pipeline),
        resource: "pipelines",
      });
      setRestartingPipelineId(null);
      addNotification(
        "success",
        t("statusMessage:restart.successTitle"),
        t("statusMessage:restart.successDescription", {
          val: `${t("pipeline")} ${pipeline.name}`,
        })
      );
      void refetchPipelines();
    } catch (error) {
      setRestartingPipelineId(null);
      addNotification(
        "danger",
        t("statusMessage:restart.failedTitle"),
        t("statusMessage:restart.failedDescription", {
          val: `${t("pipeline")} ${pipeline.name}: ${mutationErrorMessage(error)}`,
        })
      );
    }
  };

  const rowActions = (actionData: ActionData): IAction[] => [
    {
      title: t("pipeline:userActions.overview"),
      onClick: () => onOverviewHandler(actionData.id, actionData.name),
    },
    gateAction(
      {
        title: t("pipeline:userActions.actions"),
        onClick: () => onActionHandler(actionData.id, actionData.name),
        isDisabled: actionData.status === "FAILED",
      },
      canOperate,
      operateReason
    ),
    gateAction(
      {
        title: t("pipeline:userActions.monitoring"),
        onClick: () => onMonitoringHandler(actionData.id, actionData.name),
        isDisabled: actionData.status === "FAILED",
      },
      canMonitor,
      monitorReason
    ),
    gateAction(
      {
        title: t("pipeline:userActions.logs"),
        onClick: () => onLogViewHandler(actionData.id, actionData.name),
      },
      canLogs,
      logsReason
    ),
    gateAction(
      {
        title: logAction(),
        onClick: () => onLogDownloadHandler(actionData.id, actionData.name),
      },
      canLogs,
      logsReason
    ),
    {
      title: isExportLoading
        ? t("downloading")
        : t("pipeline:userActions.exportServerConfig"),
      onClick: () => {
        const pipeline = pipelinesList.find((p) => p.id === actionData.id);
        if (pipeline) onExportServerConfigHandler(pipeline);
      },
    },
    { isSeparator: true },
    gateAction(
      {
        title: t("pipeline:userActions.edit"),
        onClick: () => onEditHandler(actionData.id, actionData.name),
      },
      canWrite,
      writeReason
    ),
    gateAction(
      {
        title: t("pipeline:userActions.delete"),
        onClick: () => onDeleteHandler(actionData.id, actionData.name),
      },
      canWrite,
      writeReason
    ),
  ];

  return (
    <>
      {pipelinesError ? (
        <PageSection isWidthLimited>
          <ApiError
            errorType="large"
            title={t("statusMessage:apis.connectionErrorTitle", {
              val: t("navigation.pipeline"),
            })}
            description={t("statusMessage:apis.connectionErrorDescription")}
            onRetry={retryResource}
            secondaryActions={
              <>
                <Button variant="link" onClick={() => navigateTo("/source")}>
                  {t("goTo", { val: t("source") })}
                </Button>
                <Button
                  variant="link"
                  onClick={() => navigateTo("/destination")}
                >
                  {t("goTo", { val: t("destination") })}
                </Button>
              </>
            }
          />
        </PageSection>
      ) : (
        <>
          {pipelinesLoading ? (
            <EmptyState
              headingLevel="h4"
              icon={Spinner}
            />
          ) : (
            <>
              {pipelinesList.length > 0 ? (
                <>
                  <PageHeader
                    title={t("pipeline")}
                    description={t("pipeline:pipelinePage.description")}
                  />
                  <PageSection>
                    <Card className="pipeline-card">
                      <Toolbar
                        id="toolbar-sticky"
                        className="custom-toolbar"
                        isSticky
                      >
                        <ToolbarContent>
                          <ToolbarGroup variant="filter-group">
                            <ToolbarItem>
                              <Select
                                toggle={(toggleRef: React.Ref<MenuToggleElement>) => (
                                  <MenuToggle
                                    ref={toggleRef}
                                    icon={<FilterIcon />}
                                    onClick={() => setIsFilterSelectOpen((prev) => !prev)}
                                    isExpanded={isFilterSelectOpen}
                                    style={{ width: "140px" } as React.CSSProperties}
                                  >
                                    {FILTER_OPTIONS.find((o) => o.value === filterField)?.label ?? "Name"}
                                  </MenuToggle>
                                )}
                                onSelect={onFilterFieldSelect}
                                onOpenChange={setIsFilterSelectOpen}
                                selected={filterField}
                                isOpen={isFilterSelectOpen}
                              >
                                <SelectList>
                                  {FILTER_OPTIONS.map((option) => (
                                    <SelectOption key={option.value} value={option.value}>
                                      {option.label}
                                    </SelectOption>
                                  ))}
                                </SelectList>
                              </Select>
                            </ToolbarItem>
                            <ToolbarItem>
                              <SearchInput
                                aria-label={`Search pipelines by ${filterField}`}
                                placeholder={t("findBy",{val: filterField})}
                                value={searchQuery}
                                onChange={(_event, value) => onSearch(value)}
                                onClear={onClear}
                              />
                            </ToolbarItem>
                          </ToolbarGroup>
                          <ToolbarItem>
                            <ToggleGroup aria-label="Icon variant toggle group">
                              <PermissionButton
                                permission="pipeline:write"
                                variant="primary"
                                icon={<RhUiAddCircleIcon />}
                                onClick={() =>
                                  navigateTo("/pipeline/pipeline_designer")
                                }
                                data-tour="add-pipeline"
                              >
                                {t("addButton", {
                                  val: t("pipeline:pipeline"),
                                })}
                              </PermissionButton>
                            </ToggleGroup>
                          </ToolbarItem>
                          <ToolbarGroup align={{ default: "alignEnd" }}>
                            <ToolbarItem>
                              <Content component={ContentVariants.small}>
                                {searchQuery.length > 0
                                  ? `${searchResult.length} ${t("of")} ${pipelinesList.length} ${t("items")}`
                                  : `${pipelinesList.length} ${t("items")}`}
                              </Content>
                            </ToolbarItem>
                          </ToolbarGroup>
                        </ToolbarContent>
                      </Toolbar>
                      <Table aria-label="Pipeline Table">
                        <Thead>
                          <Tr>
                            <Th key={0} modifier="truncate" className="pipeline-name-cell">
                              {t("name")}
                            </Th>
                            <Th key={1}>{t("source")}</Th>
                            <Th key={2}>{t("destination")}</Th>
                            <Th key={3}>{t("status")}</Th>
                            <Th key={4} screenReaderText="restart" />
                            <Th key={5} screenReaderText={t("actions")} />
                          </Tr>
                        </Thead>

                        <Tbody>
                          {searchResult.length > 0 ? (
                            searchResult.map((instance: Pipeline) => (
                              <Tr key={instance.id}>
                                <Td dataLabel={t("name")} modifier="truncate" className="pipeline-name-cell">
                                  <Flex
                                    className="pipeline-name-row"
                                    alignItems={{ default: "alignItemsCenter" }}
                                    spaceItems={{ default: "spaceItemsSm" }}
                                    flexWrap={{ default: "nowrap" }}
                                  >
                                    <FlexItem className="pipeline-name-row__name">
                                      <PipelineNameLink
                                        name={instance.name}
                                        onClick={onPipelineClick(instance.id)}
                                      />
                                    </FlexItem>
                                    {isSnapshotActive(
                                      instance.activeSnapshotType,
                                      instance.activeSnapshotStatus
                                    ) && (
                                      <FlexItem className="pipeline-name-row__badge">
                                        <SnapshotStatusLabel
                                          type={instance.activeSnapshotType!}
                                          status={instance.activeSnapshotStatus!}
                                          onLabelClick={() =>
                                            navigateTo(`/pipeline/${instance.id}/snapshots`)
                                          }
                                        />
                                      </FlexItem>
                                    )}
                                  </Flex>
                                </Td>
                                <SourceField pipelineSource={instance.source} />
                                <DestinationField
                                  pipelineDestination={instance.destination}
                                />

                                <Td dataLabel={t("status")} style={{ alignContent: "center", verticalAlign: "middle" }}>
                                  {instance.status && (
                                    <PipelineStatusLabel
                                      status={instance.status}
                                      onLabelClick={onPipelineClick(instance.id)}
                                    />
                                  )}
                                </Td>
                                <Td modifier="fitContent" hasAction style={{ alignContent: "center" }}>
                                  {instance.status === "FAILED" && (
                                    <PermissionButton
                                      permission="pipeline:operate"
                                      variant="secondary"
                                      size="sm"
                                      isLoading={restartingPipelineId === instance.id}
                                      isDisabled={restartingPipelineId === instance.id}
                                      onClick={() => void onRestartHandler(instance)}
                                    >
                                      {t("pipeline:userActions.restart")}
                                    </PermissionButton>
                                  )}
                                </Td>
                                <Td dataLabel={t("actions")} isActionCell style={{ alignContent: "center" }}>
                                  <ActionsColumn
                                    items={rowActions({
                                      id: instance.id,
                                      name: instance.name,
                                      status: instance.status
                                    })}
                                  />
                                </Td>
                              </Tr>
                            ))
                          ) : (
                            <Tr>
                              <Td colSpan={8}>
                                <Bullseye>
                                  <EmptyState
                                    headingLevel="h2"
                                    titleText={t("search.title", {
                                      val: "pipeline",
                                    })}
                                    icon={SearchIcon}
                                    variant={EmptyStateVariant.sm}
                                  >
                                    <EmptyStateBody>
                                      {t("search.description")}
                                    </EmptyStateBody>
                                    <EmptyStateFooter>
                                      <EmptyStateActions>
                                        <Button
                                          variant="link"
                                          onClick={onClear}
                                        >
                                          {t("search.button")}
                                        </Button>
                                      </EmptyStateActions>
                                    </EmptyStateFooter>
                                  </EmptyState>
                                </Bullseye>
                              </Td>
                            </Tr>
                          )}
                        </Tbody>
                      </Table>
                    </Card>
                  </PageSection>
                </>
              ) : (
                <div>
                  <PipelineEmpty />
                </div>
              )}
            </>
          )}

          <Modal
            variant="medium"
            title={t("pipeline:deletePipeline")}
            isOpen={isOpen}
            onClose={() => modalToggle(false)}
            aria-labelledby={`delete pipeline model`}
            aria-describedby="modal-box-body-variant"
          >
            <ModalHeader
              title={

                <Trans
                  i18nKey="deleteModel.heading"
                  values={{ val: `"${deleteInstance.name}"`, val2: "pipeline" }}
                  components={[<span />, <i />]}
                />
              }
              description={t("deleteModel.description", {val: "pipeline"})}
              titleIconVariant="warning"
              labelId="delete-modal-title"
            />
            <ModalBody id="modal-box-body-variant">
              <Form
                onSubmit={(e) => {
                  e.preventDefault();
                  if (deleteInstanceName === deleteInstance.name) {
                    handleDelete(deleteInstance.id);
                  }
                }}
              >
                <FormGroup isRequired fieldId={`pipeline-delete-name`}>
                  <TextInput
                    id="delete-name"
                    aria-label="delete name"
                    onChange={(_e, value) => setDeleteInstanceName(value)}
                    value={deleteInstanceName}
                  />
                </FormGroup>
              </Form>
            </ModalBody>
            <ModalFooter>
              <Button
                key="confirm"
                variant="danger"
                onClick={() => handleDelete(deleteInstance.id)}
                isDisabled={deleteInstanceName !== deleteInstance.name}
                isLoading={isLoading}
              >
                {t("confirm")}
              </Button>
              <Button
                key="cancel"
                variant="link"
                onClick={() => modalToggle(false)}
              >
                {t("cancel")}
              </Button>
            </ModalFooter>
          </Modal>
        </>
      )}
    </>
  );
};

export { Pipelines };
