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
  Form,
  FormGroup,
  Modal,
  ModalBody,
  ModalFooter,
  ModalHeader,
  PageSection,
  Spinner,
  Switch,
  TextInput,
  Toolbar,
  ToolbarContent,
  ToolbarGroup,
  ToolbarItem,
  Tooltip,
} from "@patternfly/react-core";
import {
  ActionsColumn,
  IAction,
  Table,
  Tbody,
  Td,
  Th,
  Thead,
  Tr,
} from "@patternfly/react-table";
import { OutlinedBellIcon, RhUiAddCircleIcon, SearchIcon } from "@patternfly/react-icons";
import { useQueryClient } from "@tanstack/react-query";
import { gateAction } from "../../auth/permissions";
import { PermissionButton, useHasPermission, usePermissionReason } from "../../auth/PermissionButton";
import PageHeader from "@components/PageHeader";
import { useNotification } from "../../appLayout/AppNotificationContext";
import {
  ALERT_CHANNELS_QUERY_KEY,
  createAlertChannel,
  deleteAlertChannel,
  fetchAlertChannels,
  testAlertChannel,
  updateAlertChannel,
} from "../../apis/alerts";
import { requestErrorMessage } from "../../apis/client";
import ApiError from "../../components/ApiError";
import { useResourceQuery } from "../../hooks/useResourceQuery";
import {
  EmailChannelConfig,
  NotificationChannel,
  NotificationChannelRequest,
  NotificationChannelType,
  WebhookChannelConfig,
} from "./alertsTypes";
import AlertChannelFormModal from "./AlertChannelFormModal";
import { SingleSelectFilter } from "./alertsFilters";
import "./AlertEvents.css";
import { Trans, useTranslation } from "react-i18next";
import EmptyStatus from "@components/EmptyStatus";

const WEBHOOK_URL_DISPLAY_MAX = 42;

const describeChannel = (channel: NotificationChannel): string => {
  if (channel.type === "EMAIL") {
    const config = channel.config as EmailChannelConfig;
    const [first, ...rest] = config.recipients ?? [];
    return rest.length > 0 ? `${first} (+${rest.length})` : first ?? "-";
  }
  const config = channel.config as WebhookChannelConfig;
  if (!config.url) return "-";
  return config.url.length > WEBHOOK_URL_DISPLAY_MAX
    ? `${config.url.slice(0, WEBHOOK_URL_DISPLAY_MAX)}...`
    : config.url;
};

const ChannelDetails: React.FC<{ channel: NotificationChannel }> = ({ channel }) => {
  const summary = describeChannel(channel);
  let tooltip: React.ReactNode | undefined;

  if (channel.type === "EMAIL") {
    const recipients = (channel.config as EmailChannelConfig).recipients ?? [];
    if (recipients.length > 1) {
      tooltip = (
        <div>
          {recipients.map((email) => (
            <div key={email}>{email}</div>
          ))}
        </div>
      );
    }
  } else {
    const url = (channel.config as WebhookChannelConfig).url ?? "";
    if (url.length > WEBHOOK_URL_DISPLAY_MAX) {
      tooltip = url;
    }
  }

  if (!tooltip) {
    return <>{summary}</>;
  }

  return (
    <Tooltip content={tooltip}>
      <span tabIndex={0}>{summary}</span>
    </Tooltip>
  );
};

const AlertChannels: React.FC = () => {
  const queryClient = useQueryClient();
  const { addNotification } = useNotification();
  const { t } = useTranslation();
  const canWrite = useHasPermission("alert:write");
  const writeReason = usePermissionReason("alert:write") ?? "";

  const {
    data: channels = [],
    isLoading,
    isError,
    retry: retryResource,
  } = useResourceQuery<NotificationChannel[], Error>(ALERT_CHANNELS_QUERY_KEY, fetchAlertChannels);

  const [isFormOpen, setIsFormOpen] = React.useState(false);
  const [editingChannel, setEditingChannel] = React.useState<NotificationChannel | undefined>(
    undefined
  );
  const [isSaving, setIsSaving] = React.useState(false);
  const [deleteTarget, setDeleteTarget] = React.useState<NotificationChannel | undefined>(
    undefined
  );
  const [deleteConfirmName, setDeleteConfirmName] = React.useState("");
  const [isDeleting, setIsDeleting] = React.useState(false);
  const [testingId, setTestingId] = React.useState<number | undefined>(undefined);
  const [togglingChannelId, setTogglingChannelId] = React.useState<number | undefined>(undefined);
  const [typeFilter, setTypeFilter] = React.useState<NotificationChannelType | undefined>(undefined);

  const displayedChannels = React.useMemo(
    () => (typeFilter ? channels.filter((channel) => channel.type === typeFilter) : channels),
    [channels, typeFilter]
  );

  const refreshChannels = () => queryClient.invalidateQueries({
    queryKey: ALERT_CHANNELS_QUERY_KEY
  });

  const openCreateForm = () => {
    setEditingChannel(undefined);
    setIsFormOpen(true);
  };

  const openEditForm = (channel: NotificationChannel) => {
    setEditingChannel(channel);
    setIsFormOpen(true);
  };

  const closeForm = () => {
    if (isSaving) return;
    setIsFormOpen(false);
    setEditingChannel(undefined);
  };

  const handleSaveChannel = async (payload: NotificationChannelRequest) => {
    setIsSaving(true);
    try {
      if (editingChannel) {
        await updateAlertChannel(editingChannel.id, payload);
      } else {
        await createAlertChannel(payload);
      }
      addNotification(
        "success",
        editingChannel ? "Save successful" : "Create successful",
        `Channel "${payload.name}" ${editingChannel ? "updated" : "created"} successfully.`
      );
      await refreshChannels();
      setIsFormOpen(false);
      setEditingChannel(undefined);
    } catch (error) {
      addNotification(
        "danger",
        editingChannel ? "Edit failed" : "Create failed",
        `Failed to ${editingChannel ? "update" : "create"} "${payload.name}": ${requestErrorMessage(error)}`
      );
    }
    setIsSaving(false);
  };

  const requestDelete = (channel: NotificationChannel) => {
    setDeleteTarget(channel);
    setDeleteConfirmName("");
  };

  const confirmDelete = async () => {
    if (!deleteTarget) return;
    setIsDeleting(true);
    try {
      await deleteAlertChannel(deleteTarget.id);
      addNotification(
        "success",
        "Delete successful",
        `Channel "${deleteTarget.name}" deleted successfully.`
      );
      await refreshChannels();
      setDeleteTarget(undefined);
    } catch (error) {
      addNotification(
        "danger",
        "Delete failed",
        error instanceof Error ? error.message : `Failed to delete "${deleteTarget.name}".`
      );
    }
    setIsDeleting(false);
  };

  const handleTest = async (channel: NotificationChannel) => {
    setTestingId(channel.id);
    try {
      // A reachable channel that rejects the payload answers 200 with
      // `success: false`, so the failure case is not only a thrown error.
      const result = await testAlertChannel(channel.id);
      if (result?.success === false) {
        addNotification(
          "danger",
          "Test failed",
          result.message ?? `Failed to send a test to "${channel.name}".`
        );
      } else {
        addNotification(
          "success",
          "Test notification sent successfully",
          result?.message ?? `A sample payload was sent to "${channel.name}".`
        );
      }
    } catch (error) {
      addNotification("danger", "Test failed", requestErrorMessage(error));
    }
    setTestingId(undefined);
  };

  const toggleEnabled = async (channel: NotificationChannel) => {
    if (togglingChannelId !== undefined) return;
    const nextEnabled = !channel.enabled;
    setTogglingChannelId(channel.id);
    try {
      await updateAlertChannel(channel.id, {
        name: channel.name,
        type: channel.type,
        config: channel.config,
        enabled: nextEnabled,
      });
      await refreshChannels();
    } catch (error) {
      addNotification(
        "danger",
        nextEnabled ? "Enable failed" : "Disable failed",
        `Failed to ${nextEnabled ? "enable" : "disable"} "${channel.name}": ${requestErrorMessage(error)}`
      );
    }
    setTogglingChannelId(undefined);
  };

  const rowActions = (channel: NotificationChannel): IAction[] => [
    gateAction(
      {
        title: t("alert:channel.test"),
        onClick: () => {
          void handleTest(channel);
        },
        isDisabled: testingId === channel.id,
      },
      canWrite,
      writeReason
    ),
    gateAction(
      {
        title: channel.enabled ? t("alert:channel.disable") : t("alert:channel.enable"),
        onClick: () => {
          void toggleEnabled(channel);
        },
      },
      canWrite,
      writeReason
    ),
    { isSeparator: true },
    gateAction({ title: t("edit"), onClick: () => openEditForm(channel) }, canWrite, writeReason),
    gateAction({ title: t("delete"), onClick: () => requestDelete(channel) }, canWrite, writeReason),
  ];

  if (isLoading) {
    return (
      <PageSection isFilled>
        <Bullseye>
          <Spinner size="lg" aria-label="Loading notification channels" />
        </Bullseye>
      </PageSection>
    );
  }

  if (isError) {
    return (
      <PageSection isFilled>
        <Bullseye>
          <ApiError
            errorType="large"
            title={t("statusMessage:apis.connectionErrorTitle", {
              val: t("navigation.channel"),
            })}
            description={t("statusMessage:apis.connectionErrorDescription")}
            onRetry={retryResource}
          />
        </Bullseye>
      </PageSection>
    );
  }

  return (
    <div style={{ flex: 1, display: "flex", flexDirection: "column", maxHeight: "100%" }}>
      {channels.length > 0 ? (
        <>
          <PageHeader
            title={t("alert:channel.title")}
            description={t("alert:channel.titleDescription")}
          />
          <PageSection>
            <Card className="pipeline-card">
              <Toolbar id="alert-channels-toolbar-sticky" className="custom-toolbar" isSticky>
                <ToolbarContent>
                  <ToolbarGroup variant="filter-group">
                    <ToolbarItem>
                      <SingleSelectFilter
                        label={t("alert:buttons.filterBy", { val: "type" })}
                        options={["EMAIL", "WEBHOOK"] as NotificationChannelType[]}
                        selected={typeFilter}
                        onChange={setTypeFilter}
                        getLabel={(value) => (value === "EMAIL" ? "Email" : "Webhook")}
                        showToolbarFilter={false}
                        allOption="All types"
                      />
                    </ToolbarItem>
                  </ToolbarGroup>
                  <ToolbarItem>
                    <PermissionButton permission="alert:write" variant="primary" icon={<RhUiAddCircleIcon />} onClick={openCreateForm}>
                      {t("alert:buttons.addResource", { val: "channel" })}
                    </PermissionButton>
                  </ToolbarItem>
                  <ToolbarItem align={{ default: "alignEnd" }}>
                    <Content component={ContentVariants.small}>
                      {typeFilter
                        ? `${displayedChannels.length} of ${channels.length} items`
                        : `${channels.length} items`}
                    </Content>
                  </ToolbarItem>
                </ToolbarContent>
              </Toolbar>

              <Table aria-label="Notification channels table">
                <Thead>
                  <Tr>
                    <Th key={0}>{t("alert:channel.name")}</Th>
                    <Th key={1}>{t("alert:channel.type")}</Th>
                    <Th key={2}>{t("alert:channel.details")}</Th>
                    <Th key={3}>{t("alert:channel.status")}</Th>

                    <Th key={4} screenReaderText="Action" />
                  </Tr>
                </Thead>
                <Tbody>
                  {displayedChannels.length > 0 ? (
                    displayedChannels.map((channel) => (
                      <Tr key={channel.id}>
                        <Td dataLabel="Name">
                          <Button variant="link" isInline onClick={() => openEditForm(channel)}>
                            {channel.name}
                          </Button>
                        </Td>
                        <Td dataLabel="Type">
                          {channel.type === "EMAIL" ? "Email" : "Webhook"}
                        </Td>
                        <Td dataLabel="Details">
                          <ChannelDetails channel={channel} />
                        </Td>
                        <Td dataLabel="Status">
                          <Switch
                            id={`channel-enabled-${channel.id}`}
                            aria-label={`Enable ${channel.name}`}
                            isChecked={channel.enabled}
                            isDisabled={togglingChannelId === channel.id}
                            onChange={() => {
                              void toggleEnabled(channel);
                            }}
                            label={channel.enabled ? "On" : "Off"}
                          />
                        </Td>
                        <Td dataLabel="Actions" isActionCell>
                          <ActionsColumn items={rowActions(channel)} />
                        </Td>
                      </Tr>
                    ))
                  ) : (
                    <Tr>
                      <Td colSpan={5}>
                        <Bullseye>
                          <EmptyState
                            headingLevel="h2"
                            titleText={t("alert:channel.emptyFilterTitle")}
                            icon={SearchIcon}
                            variant={EmptyStateVariant.sm}
                          >
                            <EmptyStateBody>{t("alert:channel.emptyFilterDescription")}</EmptyStateBody>
                            <EmptyStateFooter>
                              <EmptyStateActions>
                                <Button variant="link" onClick={() => setTypeFilter(undefined)}>
                                  {t("clearFilter")}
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

        <EmptyStatus
          heading={t("alert:channel.emptyHeading")}
          primaryMessage={t("alert:channel.emptyDescription")}
          secondaryMessage=""
          icon={OutlinedBellIcon as React.ComponentType<unknown>}
          primaryAction={
            <PermissionButton
              permission="alert:write"
              variant="primary"
              icon={<RhUiAddCircleIcon />}
              data-tour="add-source"
              onClick={openCreateForm}
            >
              {t('addButton', { val: "channel" })}
            </PermissionButton>
          }
        />
      )}

      {isFormOpen && (
        <AlertChannelFormModal
          isOpen={isFormOpen}
          channel={editingChannel}
          existingChannels={channels}
          isSaving={isSaving}
          onClose={closeForm}
          onSave={(payload) => {
            void handleSaveChannel(payload);
          }}
        />
      )}

      <Modal
        variant="small"
        isOpen={!!deleteTarget}
        onClose={() => !isDeleting && setDeleteTarget(undefined)}
        aria-labelledby="delete-channel-modal-title"
      >
        <ModalHeader
          title={
            <Trans
              i18nKey="deleteModel.heading"
              values={{ val: `"${deleteTarget?.name}"`, val2: "channel" }}
              components={[<span />, <i />]}
            />

          }
          titleIconVariant="warning"
          description={t("alert:channel.deleteWarning")}
          labelId="delete-channel-modal-title"
        />
        <ModalBody>
          <Form
            onSubmit={(e) => {
              e.preventDefault();
              if (deleteTarget && deleteConfirmName === deleteTarget.name) void confirmDelete();
            }}
          >
            <FormGroup isRequired fieldId="delete-channel-name">
              <TextInput
                id="delete-channel-name"
                aria-label="delete channel name"
                value={deleteConfirmName}
                onChange={(_e, value) => setDeleteConfirmName(value)}
              />
            </FormGroup>
          </Form>
        </ModalBody>
        <ModalFooter>
          <Button
            variant="danger"
            isDisabled={deleteConfirmName !== deleteTarget?.name || isDeleting}
            isLoading={isDeleting}
            onClick={() => {
              void confirmDelete();
            }}
          >
            {t("delete")}
          </Button>
          <Button
            variant="link"
            isDisabled={isDeleting}
            onClick={() => setDeleteTarget(undefined)}
          >
            {t("cancel")}
          </Button>
        </ModalFooter>
      </Modal>
    </div>
  );
};

export default AlertChannels;
