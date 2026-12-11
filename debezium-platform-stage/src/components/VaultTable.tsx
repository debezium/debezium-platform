import {
  Bullseye,
  Button,
  Content,
  ContentVariants,
  EmptyState,
  EmptyStateActions,
  EmptyStateBody,
  EmptyStateFooter,
  EmptyStateVariant,
  Form,
  FormGroup,
  Label,
  LabelGroup,
  List,
  ListItem,
  Modal,
  ModalBody,
  ModalFooter,
  ModalHeader,
  Popover,
  TextInput,
} from "@patternfly/react-core";
import { SearchIcon } from "@patternfly/react-icons";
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
import React, { useState } from "react";
import { useNavigate } from "react-router-dom";
import { Trans, useTranslation } from "react-i18next";
import { useDeleteData } from "src/apis";
import { vaultPath } from "../apis/endpoints";
import type { VaultEntry, VaultUser } from "../apis/types";
import { useNotification } from "../appLayout/AppNotificationContext";
import { useHasPermission, usePermissionReason } from "../auth/PermissionButton";
import { gateAction } from "../auth/permissions";
import { VAULT_WRITE_PERMISSION } from "../pages/Vault/vaultPermissions";
import { vaultWriteErrorMessage } from "../pages/Vault/vaultWriteError";
import { vaultInUse, vaultUsageCount } from "../utils/vaultUsage";

interface IVaultTableProps {
  data: VaultEntry[];
  onClear: () => void;
}

type DeleteInstance = {
  id: number;
  name: string;
};

const UsageGroup: React.FunctionComponent<{ title: string; users: VaultUser[] }> = ({
  title,
  users,
}) =>
  users.length === 0 ? null : (
    <>
      <Content component={ContentVariants.small}>{title}</Content>
      <List isPlain>
        {users.map((user) => (
          <ListItem key={user.id}>{user.name}</ListItem>
        ))}
      </List>
    </>
  );

const VaultTable: React.FunctionComponent<IVaultTableProps> = ({ data, onClear }) => {
  const { t } = useTranslation();
  const canWrite = useHasPermission(VAULT_WRITE_PERMISSION);
  const writeReason = usePermissionReason(VAULT_WRITE_PERMISSION) ?? "";
  const navigate = useNavigate();
  const { addNotification } = useNotification();

  const [isOpen, setIsOpen] = useState<boolean>(false);
  const [deleteInstance, setDeleteInstance] = useState<DeleteInstance>({ id: 0, name: "" });
  const [deleteInstanceName, setDeleteInstanceName] = useState<string>("");
  const [isLoading, setIsLoading] = useState(false);

  const modalToggle = (toggleValue: boolean) => {
    setDeleteInstanceName("");
    setIsOpen(toggleValue);
  };

  const { mutate: deleteData } = useDeleteData({
    resource: "vaults",
    onSuccess: () => {
      modalToggle(false);
      setIsLoading(false);
      addNotification(
        "success",
        t("vault:delete.successTitle"),
        t("vault:delete.successDescription", { name: deleteInstance.name })
      );
    },
    onError: (error: Error) => {
      modalToggle(false);
      setIsLoading(false);
      // The conductor says which resources still refer to the vault: its wording is shown as it is.
      addNotification("danger", t("vault:delete.failedTitle"), vaultWriteErrorMessage(error, t));
    },
  });

  const handleDelete = (id: number) => {
    // The button and the Enter key both come here: a delete that is under way is not sent again.
    if (isLoading) {
      return;
    }
    setIsLoading(true);
    deleteData(vaultPath(id));
  };

  const rowActions = (vault: VaultEntry): IAction[] => {
    const inUse = vaultInUse(vault.usedBy);
    // A caller without the write permission sees both actions, inactive, with the reason.
    return [
      gateAction(
        {
          title: t("edit"),
          onClick: () => navigate(`/vaults/${vault.id}`),
        },
        canWrite,
        writeReason
      ),
      gateAction(
        {
          title: t("delete"),
          // A vault in use is refused by the conductor; the action says so before the user tries.
          isAriaDisabled: inUse,
          tooltipProps: inUse ? { content: t("vault:table.deleteInUse") } : undefined,
          onClick: () => {
            if (inUse) {
              return;
            }
            setDeleteInstance({ id: vault.id, name: vault.name });
            setIsOpen(true);
          },
        },
        canWrite,
        writeReason
      ),
    ];
  };

  return (
    <>
      <Table aria-label={t("vault:table.ariaLabel")}>
        <Thead>
          <Tr>
            <Th>{t("name")}</Th>
            <Th>{t("vault:table.path")}</Th>
            <Th>{t("vault:table.designTimePath")}</Th>
            <Th>{t("vault:table.keys")}</Th>
            <Th>{t("usedIn")}</Th>
            <Th screenReaderText={t("actions")} />
          </Tr>
        </Thead>
        <Tbody>
          {data.length > 0 ? (
            data.map((vault) => {
              const count = vaultUsageCount(vault.usedBy);
              return (
                <Tr key={vault.id}>
                  <Td dataLabel={t("name")}>
                    <Button variant="link" isInline onClick={() => navigate(`/vaults/${vault.id}`)}>
                      {vault.name}
                    </Button>
                    {vault.description ? (
                      <Content component={ContentVariants.small}>{vault.description}</Content>
                    ) : null}
                  </Td>
                  <Td dataLabel={t("vault:table.path")}>
                    <code>{vault.path}</code>
                  </Td>
                  <Td dataLabel={t("vault:table.designTimePath")}>
                    {vault.designTimePath ? (
                      <code>{vault.designTimePath}</code>
                    ) : (
                      <Content component={ContentVariants.small}>
                        {t("vault:table.sameAsRuntime")}
                      </Content>
                    )}
                  </Td>
                  <Td dataLabel={t("vault:table.keys")}>
                    <LabelGroup numLabels={4}>
                      {vault.items.map((key) => (
                        <Label key={key} isCompact>
                          {key}
                        </Label>
                      ))}
                    </LabelGroup>
                  </Td>
                  <Td dataLabel={t("usedIn")}>
                    {!vaultInUse(vault.usedBy) ? (
                      <Content component={ContentVariants.small}>{t("vault:table.notUsed")}</Content>
                    ) : (
                      <Popover
                        headerContent={t("vault:table.usedByTitle")}
                        bodyContent={
                          <>
                            <UsageGroup title={t("vault:table.sources")} users={vault.usedBy.sources} />
                            <UsageGroup
                              title={t("vault:table.destinations")}
                              users={vault.usedBy.destinations}
                            />
                            <UsageGroup
                              title={t("vault:table.transforms")}
                              users={vault.usedBy.transforms}
                            />
                            <UsageGroup
                              title={t("vault:table.connections")}
                              users={vault.usedBy.connections ?? []}
                            />
                            {vault.usedBy.platformSettings ? (
                              <Content component={ContentVariants.small}>
                                {t("vault:table.platformSettingsHelp")}
                              </Content>
                            ) : null}
                          </>
                        }
                      >
                        <Button variant="link" isInline>
                          {count > 0
                            ? t("vault:table.usedByCount", { count })
                            : t("vault:table.platformSettings")}
                        </Button>
                      </Popover>
                    )}
                  </Td>
                  <Td dataLabel={t("actions")} isActionCell>
                    <ActionsColumn items={rowActions(vault)} />
                  </Td>
                </Tr>
              );
            })
          ) : (
            <Tr>
              <Td colSpan={6}>
                <Bullseye>
                  <EmptyState
                    headingLevel="h2"
                    titleText={t("search.title", { val: t("vault:vault") })}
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
        aria-labelledby="vault-delete-modal-title"
        aria-describedby="vault-delete-modal-body"
      >
        <ModalHeader
          title={
            <Trans
              i18nKey="deleteModel.heading"
              values={{ val: `"${deleteInstance.name}"`, val2: t("vault:vault") }}
              components={[<span />, <i />]}
            />
          }
          titleIconVariant="warning"
          description={t("deleteModel.description", { val: t("vault:vault") })}
          labelId="vault-delete-modal-title"
        />
        <ModalBody id="vault-delete-modal-body">
          <Form
            style={{ paddingRight: 45 }}
            onSubmit={(e) => {
              e.preventDefault();
              if (deleteInstanceName === deleteInstance.name) {
                handleDelete(deleteInstance.id);
              }
            }}
          >
            <FormGroup isRequired fieldId="vault-delete-name">
              <TextInput
                id="vault-delete-name"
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
            isDisabled={deleteInstanceName !== deleteInstance.name || isLoading}
            isLoading={isLoading}
          >
            {t("deleteModel.confirm")}
          </Button>
          <Button key="cancel" variant="link" onClick={() => modalToggle(false)}>
            {t("deleteModel.cancel")}
          </Button>
        </ModalFooter>
      </Modal>
    </>
  );
};

export default VaultTable;
