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
import { PencilAltIcon, RhUiDataSinkIcon } from "@patternfly/react-icons";
import { useLocation, useParams, useSearchParams } from "react-router-dom";
import { useEffect, useRef, useState } from "react";
import { fetchData } from "../../apis/apis";
import { isNotFoundError } from "../../apis/client";
import { mutationErrorMessage, useUpdateResource } from "src/apis";

import { useNotification } from "../../appLayout/AppNotificationContext";
import { PageHeader } from "@patternfly/react-component-groups";
import { useTranslation } from "react-i18next";
import { useQuery } from "@tanstack/react-query";
import { ConnectorSchema, Destination, Payload } from "../../apis/types";
import CreateSchemaForm, {
  CreateSchemaFormHandle,
} from "@components/CreateSchemaForm";
import SchemaReviewView from "@components/SchemaReviewView";
import EditConfirmationModel from "../components/EditConfirmationModel";
import { resolveDestinationPageViewMode } from "./destinationPageNavigation";
import { catalogDescriptorPath, destinationsPath, destinationPath } from "../../apis/endpoints";
import { PermissionButton } from "../../auth/PermissionButton";
import { NotFound } from "../NotFound/NotFound";
import { ResourceMissing } from "../../components/ResourceMissing";
import { isNumericId } from "../../utils/helpers";

const EditDestination: React.FunctionComponent = () => {
  const { t } = useTranslation();
  const location = useLocation();
  const { destinationId: routeDestinationId } = useParams<{ destinationId: string }>();
  const [searchParams] = useSearchParams();
  const queryStateParam = searchParams.get("state");

  const [viewMode, setViewMode] = useState<boolean>(() =>
    resolveDestinationPageViewMode(location.state, queryStateParam)
  );
  const [isWarningOpen, setIsWarningOpen] = useState(false);
  const [pendingSave, setPendingSave] = useState<{
    values: Record<string, string>;
    setError: (fieldId: string, error: string | undefined) => void;
  } | null>(null);
  const [isLoading, setIsLoading] = useState(false);

  const formRef = useRef<CreateSchemaFormHandle>(null);
  const { addNotification } = useNotification();
  const updateDestination = useUpdateResource<Destination>();

  const { data: destinations = [] } = useQuery<Destination[], Error>({
    queryKey: ["destinations"],
    queryFn: () => fetchData<Destination[]>(destinationsPath())
  });

  const existingDestinations = React.useMemo(() => {
    return Array.isArray(destinations) ? destinations.map((d) => d.name) : [];
  }, [destinations]);

  useEffect(() => {
    setViewMode(
      resolveDestinationPageViewMode(location.state, searchParams.get("state"))
    );
    // eslint-disable-next-line react-hooks/exhaustive-deps 
  }, [routeDestinationId, location.key]);

  const {
    data: destination,
    isLoading: isDestinationLoading,
    error: destinationQueryError,
  } = useQuery<Destination, Error>({
    queryKey: ["destination", routeDestinationId],

    queryFn: () => fetchData<Destination>(destinationPath(routeDestinationId)),

    enabled: isNumericId(routeDestinationId)
  });

  const connectorType = destination?.type;
  const descriptorPath = connectorType
    ? `server-sink/${connectorType}`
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

  const destinationErrorMessage =
    destinationQueryError instanceof Error ? destinationQueryError.message : destinationQueryError
      ? String(destinationQueryError)
      : null;

  const handleSchemaSubmit = async (payload: Record<string, unknown>) => {
    setIsLoading(true);
    try {
      const updated = await updateDestination.mutateAsync({
        url: destinationPath(routeDestinationId),
        payload: payload as unknown as Payload,
        resource: "destinations",
      });
      addNotification(
        "success",
        t("statusMessage:edit.successTitle"),
        t("statusMessage:edit.successDescription", {
          val: `${updated?.name ?? destination?.name}`,
        })
      );
      setViewMode(true);
    } catch (error) {
      addNotification(
        "danger",
        t("statusMessage:edit.failedTitle"),
        t("statusMessage:edit.failedDescription", {
          val: `${destination?.name}: ${mutationErrorMessage(error)}`,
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
        t("destination:form.validationFailedGeneric", { defaultValue: "Please fill all required fields." })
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
    if (!routeDestinationId) {
      return (
        <PageSection isFilled>
          <Alert variant="warning" isInline title="No destination selected">
            Missing destination id in the URL.
          </Alert>
        </PageSection>
      );
    }

    if (isDestinationLoading) {
      return renderLoading();
    }

    if (destinationErrorMessage) {
      return (
        <PageSection isFilled>
          <Alert variant="danger" isInline title="Failed to load destination">
            {destinationErrorMessage}
          </Alert>
        </PageSection>
      );
    }

    if (!destination) {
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
            connector={destination}
            connectorSchema={connectorSchema}
            dataType={destination.type}
            connectorType="destination"
          />
        ) : (
          <CreateSchemaForm
            key={destination.id}
            ref={formRef}
            connectorSchema={connectorSchema}
            destinationId={destination.type}
            dataType={destination.type}
            initialSource={destination}
            onSubmit={handleSchemaSubmit}
            existingNames={existingDestinations}
            hideSignalCollections={true}
          />
        )}
      </PageSection>
    );
  };

  if (!isNumericId(routeDestinationId)) {
    return <NotFound />;
  }

  if (isNotFoundError(destinationQueryError)) {
    return <ResourceMissing resource="destination" resourceId={routeDestinationId || ""} />;
  }

  return (
    <>
      {viewMode ? (
        <PageHeader
          title={destination?.name || t("destination:edit.title")}
          icon={<Icon size="2xl" className="custom-header_icon" isInProgress={destination === undefined} >
            <RhUiDataSinkIcon />
          </Icon>}

          subtitle={destination?.description}
          actionMenu={
            <PermissionButton
              permission="destination:write"
              variant="secondary"
              ouiaId="edit-destination"
              icon={<PencilAltIcon />}
              onClick={() => setViewMode(false)}
            >
              {t("edit")}
            </PermissionButton>
          }
        />
      ) : (
        <PageHeader
          title={t("destination:edit.title")}
          subtitle={t("destination:edit.description")}
          icon={<Icon size="2xl" className="custom-header_icon" isInProgress={destination === undefined} >
            <RhUiDataSinkIcon />
          </Icon>}
        />
      )}

      {renderContent()}

      {!viewMode && destination && connectorSchema && (
        <PageSection className="pf-m-sticky-bottom" isFilled={false}>
          <ActionList>
            <ActionListGroup>
              <ActionListItem>
                <PermissionButton
                  permission="destination:write"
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
        type="destination"
        isWarningOpen={isWarningOpen}
        setIsWarningOpen={setIsWarningOpen}
        pendingSave={pendingSave}
        setPendingSave={setPendingSave}
        handleEdit={handleEditConfirm}
      />
    </>
  );
};

export { EditDestination };
