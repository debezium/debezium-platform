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
import { fetchData } from "../apis/apis";
import { DestinationApiResponse, Pipeline, SourceApiResponse } from "../apis/types";
import { getConnectorTypeName } from "../utils/helpers";
import ConnectorImage from "./ComponentImage";
import { useResourceQuery } from "../hooks/useResourceQuery";
import { useNavigate } from "react-router-dom";
import { useNotification } from "../appLayout/AppNotificationContext";
import { useDeleteData } from "src/apis";
import { useTranslation, Trans } from "react-i18next";
import UsedIn from "./UsedIn";
import { destinationPath, pipelinesPath, sourcePath } from "../apis/endpoints";

type TableType = "source" | "destination";

interface ISourceSinkTableProps {
  tableType: TableType;
  data: SourceApiResponse | DestinationApiResponse;
  onClear: () => void;
}

type DeleteInstance = {
  id: number;
  name: string;
};

type ActionData = {
  id: number;
  name: string;
};

const SourceSinkTable: React.FunctionComponent<ISourceSinkTableProps> = ({
  tableType,
  data,
  onClear,
}) => {
  const { t } = useTranslation();
  const navigate = useNavigate();

  const { addNotification } = useNotification();

  const [isOpen, setIsOpen] = useState<boolean>(false);
  const [deleteInstance, setDeleteInstance] = useState<DeleteInstance>({
    id: 0,
    name: "",
  });
  const [deleteInstanceName, setDeleteInstanceName] = useState<string>("");
  const [isLoading, setIsLoading] = useState(false);

  const {
    data: pipelineList = [],
    error: pipelineError,
    isLoading: isPipelineLoading,
    retry: retryPipelines,
  } = useResourceQuery<Pipeline[], Error>(
    "pipelines",
    () => fetchData<Pipeline[]>(pipelinesPath())
  );

  const { mutate: deleteData } = useDeleteData({
    resource: tableType === "source" ? "sources" : "destinations",
    onSuccess: () => {
      modalToggle(false);
      setIsLoading(false);
      addNotification(
        "success",
        `Delete successful`,
        `${tableType} deleted successfully`
      );
    },
    onError: (error) => {
      modalToggle(false);
      setIsLoading(false);
      addNotification(
        "danger",
        `Delete failed`,
        `Failed to delete ${tableType}: ${error}`
      );
    },
  });

  const handleDelete = async (id: number, type: string) => {
    setIsLoading(true);
    deleteData(type === "source" ? sourcePath(id) : destinationPath(id));
  };

  const onDeleteHandler = (id: number, name: string) => {
    setIsOpen(true);
    setDeleteInstance({ id: id, name: name });
  };

  const onEditHandler = (id: number, _name: string) => {
    navigate(`/${tableType}/${id}?state=edit`, { state: { mode: "edit" as const } });
  };

  const modalToggle = (toggleValue: boolean) => {
    setDeleteInstanceName("");
    setIsOpen(toggleValue);
  };

  const onNameClick = (id: number, tableType: TableType) => () => {
    navigate(`/${tableType}/${id}?state=view`, { state: { mode: "view" as const } });
  };

  const writePermission = `${tableType}:write`;
  const canWrite = useHasPermission(writePermission);
  const writeReason = usePermissionReason(writePermission) ?? "";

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
      <Table aria-label={`${tableType} table`}>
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
                    onClick={onNameClick(instance.id, tableType)}
                  >
                    {instance.name}
                  </Button>
                </Td>
                <Td dataLabel={t("type")}>
                  <Flex alignItems={{ default: "alignItemsCenter" }}>
                    <FlexItem>
                      <ConnectorImage connectorType={instance.type} size={23} />
                    </FlexItem>
                    <FlexItem>{getConnectorTypeName(instance.type)}</FlexItem>
                  </Flex>
                </Td>
                <Td dataLabel={t("usedIn")}>
                  <UsedIn
                    resourceList={pipelineList}
                    resourceType={"pipeline"}
                    requestedPageType={tableType}
                    instance={instance}
                    error={pipelineError}
                    isLoading={isPipelineLoading}
                    onRetry={retryPipelines}
                  />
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
                    titleText={t("search.title", { val: tableType })}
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
        aria-labelledby={`delete ${tableType} model`}
        aria-describedby="modal-box-body-variant"
      >
        <ModalHeader
          title={

            <Trans
              i18nKey="deleteModel.heading"
              values={{ val: `"${deleteInstance.name}"`, val2: tableType }}
              components={[<span />, <i />]}
            />
          }
          titleIconVariant="warning"
           description={t("deleteModel.description", {val: tableType})}
          labelId="delete-modal-title"
        />
        <ModalBody id="modal-box-body-variant">
          <Form style={{ paddingRight: 45 }}
            onSubmit={(e) => {
              e.preventDefault();
              if (deleteInstanceName === deleteInstance.name) {
                handleDelete(deleteInstance.id, tableType);
              }
            }}>
            <FormGroup isRequired fieldId={`${tableType}-delete-name`}>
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
            onClick={() => handleDelete(deleteInstance.id, tableType)}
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

export default SourceSinkTable;
