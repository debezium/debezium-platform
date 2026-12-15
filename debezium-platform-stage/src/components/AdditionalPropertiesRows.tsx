import * as React from "react";
import {
  Button,
  FormGroup,
  FormHelperText,
  FormSelect,
  FormSelectOption,
  Grid,
  GridItem,
  HelperText,
  HelperTextItem,
  Split,
  SplitItem,
  Switch,
  TextInput,
} from "@patternfly/react-core";
import { ExclamationCircleIcon, TrashIcon } from "@patternfly/react-icons";
import { useTranslation } from "react-i18next";
import VaultReferenceInput from "./VaultReferenceInput";
import type {
  AdditionalPropertyRow,
  AdditionalPropertyRowErrorCode,
  AdditionalPropertyValueKind,
} from "@utils/additionalConfigProperties";

export interface AdditionalPropertiesRowsProps {
  fieldIdPrefix: string;
  viewMode?: boolean;
  properties: Map<string, AdditionalPropertyRow>;
  rowIdsWithErrors: Set<string>;
  rowErrorCodes: Map<string, AdditionalPropertyRowErrorCode[]>;
  onDeleteRow: (rowId: string) => void;
  onPatchRow: (rowId: string, patch: Partial<AdditionalPropertyRow>) => void;
  onValueKindChange: (rowId: string, kind: AdditionalPropertyValueKind) => void;
  showAddRemove?: boolean;
}

function firstErrorMessage(
  t: (k: string, o?: Record<string, string>) => string,
  codes: AdditionalPropertyRowErrorCode[] | undefined
): string | null {
  if (!codes?.length) {
    return null;
  }
  const c = codes[0];
  return t(`connection:additionalProperties.errors.${c}`);
}

const AdditionalPropertiesRows: React.FunctionComponent<AdditionalPropertiesRowsProps> = ({
  fieldIdPrefix,
  viewMode = false,
  properties,
  rowIdsWithErrors,
  rowErrorCodes,
  onDeleteRow,
  onPatchRow,
  onValueKindChange,
  showAddRemove = true,
}) => {
  const { t } = useTranslation();

  return (
    <>
      {Array.from(properties.keys()).map((rowId) => {
        const row = properties.get(rowId)!;
        const hasError = rowIdsWithErrors.has(rowId);
        const errMsg = hasError ? firstErrorMessage(t, rowErrorCodes.get(rowId)) : null;

        return (
          <div className="additional-properties-row" key={rowId}>
            <Split hasGutter>
              <SplitItem isFilled>
                <Grid hasGutter>
                  <GridItem span={12} md={5}>
                    {/* Render the property key input box */}
                    <FormGroup
                      fieldId={`${fieldIdPrefix}-key-input-${rowId}`}
                      isRequired={!viewMode}
                    >
                      <TextInput
                        readOnlyVariant={viewMode ? "plain" : undefined}
                        isRequired={!viewMode}
                        type="text"
                        placeholder={t("connection:additionalProperties.keyPlaceholder")}
                        validated={hasError ? "error" : "default"}
                        id={`${fieldIdPrefix}-key-input-${rowId}`}
                        name={`${fieldIdPrefix}-key-input-${rowId}`}
                        value={row.key}
                        onChange={(_e, value) => onPatchRow(rowId, { key: value })}
                        aria-label={t("connection:additionalProperties.keyAria")}
                      />
                    </FormGroup>
                  </GridItem>
                  <GridItem span={12} md={2}>
                    {/* Type selector dropdown for the property value */}
                    <FormGroup fieldId={`${fieldIdPrefix}-type-${rowId}`}>
                      <FormSelect
                        id={`${fieldIdPrefix}-type-${rowId}`}
                        value={row.valueKind}
                        validated={hasError ? "error" : "default"}
                        isDisabled={viewMode}
                        onChange={(_e, value) =>
                          onValueKindChange(rowId, value as AdditionalPropertyValueKind)
                        }
                        aria-label={t("connection:additionalProperties.valueTypeAria")}
                      >
                        <FormSelectOption value="string" label={t("connection:additionalProperties.typeString")} />
                        <FormSelectOption value="boolean" label={t("connection:additionalProperties.typeBoolean")} />
                        <FormSelectOption value="integer" label={t("connection:additionalProperties.typeInteger")} />
                      </FormSelect>
                    </FormGroup>
                  </GridItem>
                  <GridItem span={12} md={5}>
                    {/* Render input based on the selected value type */}
                    {row.valueKind === "string" && (
                      <FormGroup fieldId={`${fieldIdPrefix}-value-input-${rowId}`} isRequired={!viewMode}>
                        <VaultReferenceInput
                          readOnlyVariant={viewMode ? "plain" : undefined}
                          isRequired={!viewMode}
                          type="text"
                          id={`${fieldIdPrefix}-value-input-${rowId}`}
                          placeholder={t("connection:additionalProperties.valuePlaceholder")}
                          validated={hasError ? "error" : "default"}
                          name={`${fieldIdPrefix}-value-input-${rowId}`}
                          value={row.stringValue}
                          onChange={(_e, value) => onPatchRow(rowId, { stringValue: value })}
                          aria-label={t("connection:additionalProperties.valueAria")}
                        />
                      </FormGroup>
                    )}
                    {row.valueKind === "boolean" && (
                      <FormGroup fieldId={`${fieldIdPrefix}-value-input-${rowId}`}>
                        <div
                          style={{
                            display: "flex",
                            justifyContent: "center",
                            width: "100%",
                          }}
                        >
                          <Switch
                            id={`${fieldIdPrefix}-value-input-${rowId}`}
                            isChecked={row.booleanValue}
                            onChange={(_e, checked) => onPatchRow(rowId, { booleanValue: checked })}
                            isDisabled={viewMode}
                            label={
                              row.booleanValue
                                ? t("connection:additionalProperties.booleanTrue")
                                : t("connection:additionalProperties.booleanFalse")
                            }
                          />
                        </div>
                      </FormGroup>
                    )}
                    {row.valueKind === "integer" && (
                      <FormGroup fieldId={`${fieldIdPrefix}-value-input-${rowId}`} isRequired={!viewMode}>
                        <TextInput
                          readOnlyVariant={viewMode ? "plain" : undefined}
                          isRequired={!viewMode}
                          type="text"
                          inputMode="numeric"
                          id={`${fieldIdPrefix}-value-input-${rowId}`}
                          placeholder={t("connection:additionalProperties.integerPlaceholder")}
                          validated={hasError ? "error" : "default"}
                          name={`${fieldIdPrefix}-value-input-${rowId}`}
                          value={row.integerInput}
                          onChange={(_e, value) => onPatchRow(rowId, { integerInput: value })}
                          aria-label={t("connection:additionalProperties.integerAria")}
                        />
                      </FormGroup>
                    )}
                    {errMsg && (
                      <FormHelperText>
                        <HelperText>
                          <HelperTextItem icon={<ExclamationCircleIcon />} variant="error">
                            {errMsg}
                          </HelperTextItem>
                        </HelperText>
                      </FormHelperText>
                    )}
                  </GridItem>
                </Grid>
              </SplitItem>
              {showAddRemove && (
                <SplitItem>
                  <Button
                    variant="plain"
                    isDisabled={viewMode}
                    aria-label={t("connection:additionalProperties.removeRowAria")}
                    onClick={() => onDeleteRow(rowId)}
                  >
                    <TrashIcon />
                  </Button>
                </SplitItem>
              )}
            </Split>
          </div>
        );
      })}
    </>
  );
};

export { AdditionalPropertiesRows };
