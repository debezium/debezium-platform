import * as React from "react";
import { useState } from "react";
import {
  ActionGroup,
  Alert,
  Button,
  ClipboardCopy,
  Content,
  ContentVariants,
  Form,
  FormGroup,
  FormHelperText,
  HelperText,
  HelperTextItem,
  InputGroup,
  InputGroupItem,
  Label,
  LabelGroup,
  TextArea,
  TextInput,
} from "@patternfly/react-core";
import { useTranslation } from "react-i18next";
import type { VaultPayload } from "src/apis/types";
import { isValidVaultName, vaultReference } from "@utils/vaultReference";
import { PermissionButton } from "../../auth/PermissionButton";
import { VAULT_WRITE_PERMISSION } from "./vaultPermissions";
import {
  toVaultPayload,
  validateVaultForm,
  type VaultFormErrors,
  type VaultFormValues,
} from "./vaultFormModel";

interface IVaultFormProps {
  initialValues: VaultFormValues;
  /** True when anything refers to the vault: its name is then fixed. */
  nameLocked?: boolean;
  submitLabel: string;
  isSubmitting: boolean;
  /** What the conductor answered when it refused the last save. */
  submitError?: string;
  onSubmit: (payload: VaultPayload) => void;
  onCancel: () => void;
}

const VaultForm: React.FunctionComponent<IVaultFormProps> = ({
  initialValues,
  nameLocked = false,
  submitLabel,
  isSubmitting,
  submitError,
  onSubmit,
  onCancel,
}) => {
  const { t } = useTranslation();
  const [values, setValues] = useState<VaultFormValues>(initialValues);
  const [pendingKey, setPendingKey] = useState("");
  const [showErrors, setShowErrors] = useState(false);

  const errors = validateVaultForm(values);
  const visibleErrors: VaultFormErrors = showErrors ? errors : {};

  const set = <K extends keyof VaultFormValues>(field: K, value: VaultFormValues[K]) =>
    setValues((previous) => ({ ...previous, [field]: value }));

  const addKey = () => {
    const key = pendingKey.trim();
    if (key && !values.items.includes(key)) {
      set("items", [...values.items, key]);
    }
    setPendingKey("");
  };

  const removeKey = (key: string) =>
    set(
      "items",
      values.items.filter((item) => item !== key)
    );

  const handleSubmit = (event: React.FormEvent) => {
    event.preventDefault();
    // A key typed but not yet added counts. Without this the vault would be saved without
    // it, and nothing would tell the user.
    const key = pendingKey.trim();
    const submitted =
      key && !values.items.includes(key) ? { ...values, items: [...values.items, key] } : values;
    setValues(submitted);
    setPendingKey("");
    setShowErrors(true);
    if (Object.keys(validateVaultForm(submitted)).length === 0) {
      onSubmit(toVaultPayload(submitted));
    }
  };

  const name = values.name.trim();
  const referencesReady = isValidVaultName(name) && values.items.length > 0;

  return (
    <Form isWidthLimited onSubmit={handleSubmit} noValidate>
      {submitError ? (
        <Alert variant="danger" isInline title={t("vault:form.saveFailedTitle")}>
          {submitError}
        </Alert>
      ) : null}

      <FormGroup label={t("vault:form.name")} isRequired fieldId="vault-name">
        <TextInput
          id="vault-name"
          aria-label={t("vault:form.name")}
          value={values.name}
          isRequired
          readOnlyVariant={nameLocked ? "default" : undefined}
          validated={visibleErrors.name ? "error" : "default"}
          onChange={(_event, value) => set("name", value)}
        />
        <FormHelperText>
          <HelperText>
            <HelperTextItem variant={visibleErrors.name ? "error" : "default"}>
              {visibleErrors.name
                ? t(`vault:${visibleErrors.name}`)
                : nameLocked
                  ? t("vault:form.nameInUse")
                  : t("vault:form.nameHelp")}
            </HelperTextItem>
          </HelperText>
        </FormHelperText>
      </FormGroup>

      <FormGroup label={t("vault:form.description")} fieldId="vault-description">
        <TextArea
          id="vault-description"
          aria-label={t("vault:form.description")}
          value={values.description}
          resizeOrientation="vertical"
          onChange={(_event, value) => set("description", value)}
        />
      </FormGroup>

      <FormGroup label={t("vault:form.path")} isRequired fieldId="vault-path">
        <TextInput
          id="vault-path"
          aria-label={t("vault:form.path")}
          value={values.path}
          isRequired
          validated={visibleErrors.path ? "error" : "default"}
          onChange={(_event, value) => set("path", value)}
        />
        <FormHelperText>
          <HelperText>
            <HelperTextItem variant={visibleErrors.path ? "error" : "default"}>
              {visibleErrors.path ? t(`vault:${visibleErrors.path}`) : t("vault:form.pathHelp")}
            </HelperTextItem>
          </HelperText>
        </FormHelperText>
      </FormGroup>

      <FormGroup label={t("vault:form.designTimePath")} fieldId="vault-design-time-path">
        <TextInput
          id="vault-design-time-path"
          aria-label={t("vault:form.designTimePath")}
          value={values.designTimePath}
          onChange={(_event, value) => set("designTimePath", value)}
        />
        <FormHelperText>
          <HelperText>
            <HelperTextItem>{t("vault:form.designTimePathHelp")}</HelperTextItem>
          </HelperText>
        </FormHelperText>
      </FormGroup>

      <FormGroup label={t("vault:form.keys")} isRequired fieldId="vault-key">
        <InputGroup>
          <InputGroupItem isFill>
            <TextInput
              id="vault-key"
              aria-label={t("vault:form.keyPlaceholder")}
              placeholder={t("vault:form.keyPlaceholder")}
              value={pendingKey}
              validated={visibleErrors.items ? "error" : "default"}
              onChange={(_event, value) => setPendingKey(value)}
              onKeyDown={(event) => {
                // Enter adds the key. It must not send the form with a half-typed list.
                if (event.key === "Enter") {
                  event.preventDefault();
                  addKey();
                }
              }}
            />
          </InputGroupItem>
          <InputGroupItem>
            <Button variant="control" onClick={addKey} isDisabled={!pendingKey.trim()}>
              {t("vault:form.keyAdd")}
            </Button>
          </InputGroupItem>
        </InputGroup>
        {values.items.length > 0 ? (
          <LabelGroup style={{ marginTop: "8px" }} numLabels={12}>
            {values.items.map((key) => (
              <Label
                key={key}
                onClose={() => removeKey(key)}
                closeBtnAriaLabel={t("vault:form.keyRemove", { key })}
              >
                {key}
              </Label>
            ))}
          </LabelGroup>
        ) : null}
        <FormHelperText>
          <HelperText>
            <HelperTextItem variant={visibleErrors.items ? "error" : "default"}>
              {visibleErrors.items ? t(`vault:${visibleErrors.items}`) : t("vault:form.keysHelp")}
            </HelperTextItem>
          </HelperText>
        </FormHelperText>
      </FormGroup>

      <FormGroup label={t("vault:form.references")} fieldId="vault-references">
        {referencesReady ? (
          <>
            <Content component={ContentVariants.small}>{t("vault:form.referencesHelp")}</Content>
            {values.items.map((key) => (
              <ClipboardCopy
                key={key}
                isReadOnly
                hoverTip={t("copy")}
                clickTip={t("copied")}
                style={{ marginTop: "4px" }}
              >
                {vaultReference(name, key)}
              </ClipboardCopy>
            ))}
          </>
        ) : (
          <Content component={ContentVariants.small}>{t("vault:form.referencesEmpty")}</Content>
        )}
      </FormGroup>

      <ActionGroup>
        <PermissionButton
          permission={VAULT_WRITE_PERMISSION}
          variant="primary"
          type="submit"
          isLoading={isSubmitting}
          isDisabled={isSubmitting}
        >
          {submitLabel}
        </PermissionButton>
        <Button variant="link" onClick={onCancel}>
          {t("vault:form.cancel")}
        </Button>
      </ActionGroup>
    </Form>
  );
};

export default VaultForm;
