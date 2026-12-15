import {
  FormGroup,
  FormGroupLabelHelp,
  FormHelperText,
  HelperText,
  HelperTextItem,
  Label,
  Popover,
  TextInput,
  Switch,
  FormSelect,
  FormSelectOption,
} from "@patternfly/react-core";
import { ExclamationCircleIcon } from "@patternfly/react-icons";
import { SchemaProperty } from "../apis/types";
import { capitalizeLabel } from "@utils/helpers";
import VaultReferenceInput from "./VaultReferenceInput";
import "./SchemaField.css";

interface SchemaFieldProps {
  property: SchemaProperty;
  value: string;
  onChange: (name: string, value: string) => void;
  error?: string;
  isDependant?: boolean;
  readOnly?: boolean;
}

const getEnumValues = (property: SchemaProperty): string[] | undefined => {
  const enumValidation = property.validation.find((v) => v.type === "enum");
  return enumValidation?.values;
};

const SchemaField: React.FC<SchemaFieldProps> = ({
  property,
  value,
  onChange,
  error,
  isDependant,
  readOnly,
}) => {
  const enumValues = getEnumValues(property);
  const fieldId = `schema-field-${property.name}`;
  const displayLabel = capitalizeLabel(property.display.label);

  const renderField = () => {
    if (enumValues && enumValues.length > 0) {
      return (
        <FormSelect
          id={fieldId}
          value={value}
          onChange={(_e, val) => onChange(property.name, val)}
          aria-label={displayLabel}
          validated={error ? "error" : "default"}
          isDisabled={readOnly}
        >
          {!value && (
            <FormSelectOption key="" value="" label="Select an option" />
          )}
          {enumValues.map((opt) => (
            <FormSelectOption key={opt} value={opt} label={opt} />
          ))}
        </FormSelect>
      );
    }

    if (property.type === "boolean") {
      return (
        <Switch
          id={fieldId}
          label="Enabled"
          isChecked={value === "true"}
          onChange={(_e, checked) =>
            onChange(property.name, String(checked))
          }
          aria-label={displayLabel}
          isDisabled={readOnly}
        />
      );
    }

    if (property.type === "number") {
      return (
        <TextInput
          id={fieldId}
          type="number"
          value={value}
          onChange={(_e, val) => onChange(property.name, val)}
          aria-label={displayLabel}
          validated={error ? "error" : "default"}
          readOnly={!!readOnly}
          readOnlyVariant={readOnly ? "plain" : undefined}
        />
      );
    }

    return (
      <VaultReferenceInput
        id={fieldId}
        type="text"
        value={value}
        onChange={(_e, val) => onChange(property.name, val)}
        aria-label={displayLabel}
        validated={error ? "error" : "default"}
        readOnly={!!readOnly}
        readOnlyVariant={readOnly ? "plain" : undefined}
      />
    );
  };

  const fieldLabel = isDependant ? (
    <>
      {displayLabel}
      <Label isCompact color="teal" className="schema-field__conditional-badge">
      Connector adapter: logminner
      </Label>
    </>
  ) : (
    displayLabel
  );

  return (
    <div className={isDependant ? "schema-field--dependant" : undefined}>
      <FormGroup
        label={fieldLabel}
        isRequired={property.required}
        fieldId={fieldId}
        labelHelp={
          property.display.description ? (
            <Popover bodyContent={property.display.description}>
              <FormGroupLabelHelp
                aria-label={`More info for ${displayLabel}`}
              />
            </Popover>
          ) : undefined
        }
      >
        {renderField()}
        {error ? (
          <FormHelperText>
            <HelperText>
              <HelperTextItem icon={<ExclamationCircleIcon />} variant="error">
                {error}
              </HelperTextItem>
            </HelperText>
          </FormHelperText>
        ) : null}
      </FormGroup>
    </div>
  );
};

export default SchemaField;
