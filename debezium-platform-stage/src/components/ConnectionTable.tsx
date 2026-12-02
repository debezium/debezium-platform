/* eslint-disable @typescript-eslint/no-unused-vars */
import {
  Flex,
  FlexItem,
  Bullseye,
  EmptyState,
  EmptyStateVariant,
  EmptyStateBody,
  EmptyStateFooter,
  EmptyStateActions,
  Button,
  Modal,
  ModalBody,
  ModalFooter,
  ModalHeader,
  Form,
  FormGroup,
  TextInput,
} from "@patternfly/react-core";
import { SearchIcon } from "@patternfly/react-icons";
import { gateAction } from "../auth/permissions";
import { useHasPermission, usePermissionReason } from "../auth/PermissionButton";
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
import React, { useState } from "react";
import {
  ConnectionsApiResponse,
  Destination,
  Source,
} from "../apis/types";
import { getConnectionRole, getConnectorTypeName } from "../utils/helpers";
import ConnectorImage from "./ComponentImage";

import { Catalog } from "../apis/types";
import { useNavigate } from "react-router-dom";
import { useNotification } from "../appLayout/AppNotificationContext";
import { useDeleteData } from "src/apis";
import { Trans, useTranslation } from "react-i18next";
import UsedIn from "./UsedIn";
import { connectionPath } from "../apis/endpoints";

interface IConnectionTableProps {
  data: ConnectionsApiResponse;
  sourceList: Source[];
  destinationList: Destination[];
  catalog: Catalog[];
  onClear: () => void;
  sourcesError?: Error | null;
  isSourcesLoading?: boolean;
  retrySources?: () => void;
  destinationsError?: Error | null;
  isDestinationsLoading?: boolean;
  retryDestinations?: () => void;
}

type DeleteInstance = {
  id: number;
  name: string;
};

type ActionData = {
  id: number;
  name: string;
};

const ConnectionTable: React.FunctionComponent<IConnectionTableProps> = ({
  data,
  sourceList,
  destinationList,
  catalog,
  onClear,
  sourcesError,
  isSourcesLoading,
  retrySources,
  destinationsError,
  isDestinationsLoading,
  retryDestinations,
}) => {
  const { t } = useTranslation();
  const canWrite = useHasPermission("connection:write");
  const writeReason = usePermissionReason("connection:write") ?? "";
  const navigate = useNavigate();

  const { addNotification } = useNotification();

  const [isOpen, setIsOpen] = useState<boolean>(false);
  const [deleteInstance, setDeleteInstance] = useState<DeleteInstance>({
    id: 0,
    name: "",
  });
  const [deleteInstanceName, setDeleteInstanceName] = useState<string>("");
  const [isLoading, setIsLoading] = useState(false);

  const { mutate: deleteData } = useDeleteData({
    resource: "connections",
    onSuccess: () => {
      modalToggle(false);
      setIsLoading(false);
      addNotification(
        "success",
        `Delete successful`,
        `Connection deleted successfully`
      );
    },
    onError: (error: Error) => {
      modalToggle(false);
      setIsLoading(false);
      const rawMessage = error?.message ?? "";
      // Extract the [ERROR: ...]  (if present)
      const errorSegmentMatch = rawMessage.match(/\[ERROR:([\s\S]*?)\]/) || rawMessage.match(/\[Error:([\s\S]*?)\]/);
      const errorSegmentRaw = errorSegmentMatch ? errorSegmentMatch[1].trim() : "";
      let errorSummary = errorSegmentRaw;
      let errorDetail = "";
      const detailIndex = errorSegmentRaw.indexOf("Detail:");
      if (detailIndex >= 0) {
        errorSummary = errorSegmentRaw.substring(0, detailIndex).trim();
        errorDetail = errorSegmentRaw.substring(detailIndex + "Detail:".length).trim();
      }

      const descriptionParts = [
        rawMessage.includes(": ") ? rawMessage.split(": ", 1)[0] : rawMessage,
        errorSummary ? `ERROR: ${errorSummary}` : "",
        errorDetail ? `Detail: ${errorDetail}` : "",
      ].filter(Boolean);

      const description = descriptionParts.join("\n");

      addNotification("danger", `Delete failed`, description);
    },
  });

  const handleDelete = async (id: number) => {
    setIsLoading(true);
    const url = connectionPath(id);
    deleteData(url);
  };

  const onDeleteHandler = (id: number, name: string) => {
    setIsOpen(true);
    setDeleteInstance({ id: id, name: name });
  };

  const onEditHandler = (id: number, _name: string) => {
    navigate(`/connections/${id}?state=edit`);
  };

  const modalToggle = (toggleValue: boolean) => {
    setDeleteInstanceName("");
    setIsOpen(toggleValue);
  };

  const onNameClick = (id: number) => () => {
    navigate(`/connections/${id}?state=view`);
  };

  const rowActions = (actionData: ActionData): IAction[] => [
    gateAction(
      {
        title: t("edit"),
        onClick: () => onEditHandler(actionData.id, actionData.name),
      },
      canWrite,
      writeReason
    ),
    gateAction(
      {
        title: t("delete"),
        onClick: () => onDeleteHandler(actionData.id, actionData.name),
      },
      canWrite,
      writeReason
    ),
  ];

  return (
    <>
      <Table aria-label={`connection table`}>
        <Thead>
          <Tr>
            <Th key={0}>{t("name")}</Th>
            <Th key={1}>{t("type")}</Th>
            <Th key={2}>{t("usedIn")}</Th>
          </Tr>
        </Thead>
        <Tbody>
          {data.length > 0 ? (
            data.map((instance) => (
              <Tr key={instance.id}>
                <Td dataLabel={t("name")}>
                  <Button
                    variant="link"
                    isInline
                    onClick={onNameClick(instance.id)}
                  >
                    {instance.name}
                  </Button>
                </Td>
                <Td dataLabel={t("type")}>
                  <Flex alignItems={{ default: "alignItemsCenter" }}>
                    <FlexItem>
                      <ConnectorImage connectorType={instance.type.toLowerCase()} size={23} />
                    </FlexItem>
                    <FlexItem>{getConnectorTypeName(instance.type.toLowerCase())}</FlexItem>
                  </Flex>
                </Td>
                <Td dataLabel={t("usedIn")}>
                  {(() => {
                    const role = getConnectionRole(instance.type.toLowerCase(), catalog);
                    const isSource = role === "source";
                    return (
                      <UsedIn
                        resourceList={isSource ? sourceList : destinationList}
                        resourceType={role || ""}
                        requestedPageType={"connection"}
                        instance={instance}
                        error={isSource ? sourcesError : destinationsError}
                        isLoading={isSource ? isSourcesLoading : isDestinationsLoading}
                        onRetry={isSource ? retrySources : retryDestinations}
                      />
                    );
                  })()}
                </Td>
                <Td dataLabel={t("actions")} isActionCell>
                  <ActionsColumn
                    items={rowActions({ id: instance.id, name: instance.name })}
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
                    titleText={t("search.title", { val: "connection" })}
                    icon={SearchIcon}
                    variant={EmptyStateVariant.sm}
                  >
                    <EmptyStateBody>{t("search.description")}</EmptyStateBody>
                    <EmptyStateFooter>
                      <EmptyStateActions>
                        <Button variant="link" onClick={onClear}>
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
      <Modal
        variant="medium"
        title={t("deleteModel.title")}
        isOpen={isOpen}
        onClose={() => modalToggle(false)}
        aria-labelledby={`delete connection model`}
        aria-describedby="modal-box-body-variant"
      >
        <ModalHeader
          title={
            <Trans
              i18nKey="deleteModel.heading"
              values={{ val: `"${deleteInstance.name}"`, val2: "connection" }}
              components={[<span />, <i />]}
            />
          }
          titleIconVariant="warning"
            description={t("deleteModel.description", {val: "connection"})}
          labelId="delete-modal-title"
        />
        <ModalBody id="modal-box-body-variant">
          <Form style={{ paddingRight: 45 }}
            onSubmit={(e) => {
              e.preventDefault();
              if (deleteInstanceName === deleteInstance.name) {
                handleDelete(deleteInstance.id);
              }
            }}
          >
            <FormGroup isRequired fieldId={`connection-delete-name`}>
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
            {t("deleteModel.confirm")}
          </Button>
          <Button
            key="cancel"
            variant="link"
            onClick={() => modalToggle(false)}
          >
            {t("deleteModel.cancel")}
          </Button>
        </ModalFooter>
      </Modal>
    </>
  );
};

export default ConnectionTable;
