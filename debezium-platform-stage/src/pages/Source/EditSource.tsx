import * as React from "react";
import {
  ActionList,
  ActionListGroup,
  ActionListItem,
  Alert,
  Button,
  ButtonType,
  Icon,
  PageSection,
  Skeleton,
} from "@patternfly/react-core";
import { PencilAltIcon, RhUiDataSourceIcon } from "@patternfly/react-icons";
import { useLocation, useParams, useSearchParams } from "react-router-dom";
import { useEffect, useRef, useState } from "react";
import { fetchData } from "../../apis/apis";
import { isNotFoundError } from "../../apis/client";
import { mutationErrorMessage, useUpdateResource } from "src/apis";

import { useNotification } from "../../appLayout/AppNotificationContext";
import { PageHeader } from "@patternfly/react-component-groups";
import { useTranslation } from "react-i18next";
import { useQuery } from "@tanstack/react-query";
import { ConnectorSchema, Payload, Source } from "../../apis/types";
import CreateSchemaForm, {
  CreateSchemaFormHandle,
} from "@components/CreateSchemaForm";
import SchemaReviewView from "@components/SchemaReviewView";
import EditConfirmationModel from "../components/EditConfirmationModel";
import { resolveSourcePageViewMode } from "./sourcePageNavigation";
import { catalogDescriptorPath, sourcesPath, sourcePath } from "../../apis/endpoints";
import { PermissionButton } from "../../auth/PermissionButton";
import { NotFound } from "../NotFound/NotFound";
import { ResourceMissing } from "../../components/ResourceMissing";
import { isNumericId } from "../../utils/helpers";

const EditSource: React.FunctionComponent = () => {
  const { t } = useTranslation();
  const location = useLocation();
  const { sourceId: routeSourceId } = useParams<{ sourceId: string }>();
  const [searchParams] = useSearchParams();
  const queryStateParam = searchParams.get("state");

  const [viewMode, setViewMode] = useState<boolean>(() =>
    resolveSourcePageViewMode(location.state, queryStateParam)
  );
  const [isWarningOpen, setIsWarningOpen] = useState(false);
  const [pendingSave, setPendingSave] = useState<{
    values: Record<string, string>;
    setError: (fieldId: string, error: string | undefined) => void;
  } | null>(null);
  const [isLoading, setIsLoading] = useState(false);

  const formRef = useRef<CreateSchemaFormHandle>(null);
  const { addNotification } = useNotification();
  const updateSource = useUpdateResource<Source>();

  const { data: sources = [] } = useQuery<Source[], Error>({
    queryKey: ["sources"],
    queryFn: () => fetchData<Source[]>(sourcesPath())
  });

  const existingSources = React.useMemo(() => {
    return Array.isArray(sources) ? sources.map((s) => s.name) : [];
  }, [sources]);

  useEffect(() => {
    setViewMode(
      resolveSourcePageViewMode(location.state, searchParams.get("state"))
    );
    // eslint-disable-next-line react-hooks/exhaustive-deps 
  }, [routeSourceId, location.key]);

  const {
    data: source,
    isLoading: isSourceLoading,
    error: sourceQueryError,
  } = useQuery<Source, Error>({
    queryKey: ["source", routeSourceId],

    queryFn: () => fetchData<Source>(sourcePath(routeSourceId)),

    enabled: isNumericId(routeSourceId)
  });

  const connectorType = source?.type;
  const descriptorPath = connectorType
    ? `source-connector/${connectorType}`
    : null;

  const {
    data: connectorSchema,
    isLoading: isSchemaLoading,
    error: schemaError,
  } = useQuery<ConnectorSchema, Error>({
    queryKey: ["connectorSchema", descriptorPath],
    queryFn: () => fetchData<ConnectorSchema>(catalogDescriptorPath(descriptorPath)),
    enabled: !!descriptorPath
  });

  const sourceErrorMessage =
    sourceQueryError instanceof Error ? sourceQueryError.message : sourceQueryError
      ? String(sourceQueryError)
      : null;

  const handleSchemaSubmit = async (payload: Record<string, unknown>) => {
    setIsLoading(true);
    try {
      const updated = await updateSource.mutateAsync({
        url: sourcePath(routeSourceId),
        payload: payload as unknown as Payload,
        resource: "sources",
      });
      addNotification(
        "success",
        t("statusMessage:edit.successTitle"),
        t("statusMessage:edit.successDescription", {
          val: `${updated?.name ?? source?.name}`,
        })
      );
      setViewMode(true);
    } catch (error) {
      addNotification(
        "danger",
        t("statusMessage:edit.failedTitle"),
        t("statusMessage:edit.failedDescription", {
          val: `${source?.name}: ${mutationErrorMessage(error)}`,
        })
      );
    } finally {
      setIsLoading(false);
    }
  };

  const handleEditConfirm = (
    values: Record<string, string>,
    setError: (fieldId: string, error: string | undefined) => void
  ) => {
    void values;
    void setError;
    formRef.current?.submit();
  };

  const onSaveClick = () => {
    const form = formRef.current;
    if (!form?.validate()) {
      addNotification(
        "danger",
        t("statusMessage:edit.failedTitle", { defaultValue: "Update failed" }),
        form?.getLastValidationFailureBody() ??
        t("source:form.validationFailedGeneric", { defaultValue: "Please fill all required fields." })
      );
      return;
    }
    setPendingSave({ values: {}, setError: () => { } });
    setIsWarningOpen(true);
  };

  const renderLoading = () => (
    <PageSection isFilled>
      <Skeleton fontSize="2xl" width="40%" />
      <br />
      <Skeleton fontSize="md" width="60%" />
      <br />
      <Skeleton fontSize="md" width="80%" />
    </PageSection>
  );

  const renderContent = () => {
    if (!routeSourceId) {
      return (
        <PageSection isFilled>
          <Alert variant="warning" isInline title="No source selected">
            Missing source id in the URL.
          </Alert>
        </PageSection>
      );
    }

    if (isSourceLoading) {
      return renderLoading();
    }

    if (sourceErrorMessage) {
      return (
        <PageSection isFilled>
          <Alert variant="danger" isInline title="Failed to load source">
            {sourceErrorMessage}
          </Alert>
        </PageSection>
      );
    }

    if (!source) {
      return null;
    }

    if (isSchemaLoading) {
      return renderLoading();
    }

    if (schemaError) {
      return (
        <PageSection isFilled>
          <Alert variant="danger" isInline title="Failed to load connector schema">
            {schemaError.message}
          </Alert>
        </PageSection>
      );
    }

    if (!connectorSchema) {
      return null;
    }

    return (
      <PageSection isFilled>
        {viewMode ? (
          <SchemaReviewView
            connector={source}
            connectorSchema={connectorSchema}
            dataType={source.type}
            connectorType="source"
          />
        ) : (
          <CreateSchemaForm
            key={source.id}
            ref={formRef}
            connectorSchema={connectorSchema}
            sourceId={source.type}
            dataType={source.type}
            initialSource={source}
            onSubmit={handleSchemaSubmit}
            existingNames={existingSources}
          />
        )}
      </PageSection>
    );
  };

  if (!isNumericId(routeSourceId)) {
    return <NotFound />;
  }

  if (isNotFoundError(sourceQueryError)) {
    return <ResourceMissing resource="source" resourceId={routeSourceId || ""}/>;
  }

  return (
    <>
      {viewMode ? (
        <PageHeader
          title={source?.name || t("source:edit.title")}
          //  icon={source ? <ConnectorImage connectorType={source?.type || ""}/> : <Spinner aria-label="Loading ..." />}
          icon={<Icon size="2xl" className="custom-header_icon" isInProgress={source === undefined} >
            <RhUiDataSourceIcon />
          </Icon>}

          subtitle={source?.description}
          actionMenu={
            <PermissionButton
              permission="source:write"
              variant="secondary"
              ouiaId="edit-source"
              icon={<PencilAltIcon />}
              onClick={() => setViewMode(false)}
            >
              {t("edit")}
            </PermissionButton>
          }
        />
      ) : (
        <PageHeader
          title={t("source:edit.title")}
          subtitle={t("source:edit.description")}
          icon={<Icon size="2xl" className="custom-header_icon" isInProgress={source === undefined} >
            <RhUiDataSourceIcon />
          </Icon>}
        // icon={source ? <ConnectorImage connectorType={source?.type || ""}/> : <Spinner aria-label="Loading ..." />}
        />
      )}

      {renderContent()}

      {!viewMode && source && connectorSchema && (
        <PageSection className="pf-m-sticky-bottom" isFilled={false}>
          <ActionList>
            <ActionListGroup>
              <ActionListItem>
                <PermissionButton
                  permission="source:write"
                  variant="primary"
                  isLoading={isLoading}
                  isDisabled={isLoading || isSchemaLoading || !!schemaError}
                  type={ButtonType.submit}
                  onClick={(e) => {
                    e.preventDefault();
                    onSaveClick();
                  }}
                >
                  {t("saveChanges")}
                </PermissionButton>
              </ActionListItem>
              <ActionListItem>
                <Button variant="link" onClick={() => setViewMode(true)}>
                  {t("cancel")}
                </Button>
              </ActionListItem>
            </ActionListGroup>
          </ActionList>
        </PageSection>
      )}

      <EditConfirmationModel
        type="source"
        isWarningOpen={isWarningOpen}
        setIsWarningOpen={setIsWarningOpen}
        pendingSave={pendingSave}
        setPendingSave={setPendingSave}
        handleEdit={handleEditConfirm}
      />
    </>
  );
};

export { EditSource };
