import type { VaultPayload } from "src/apis/types";
import { isValidVaultName } from "@utils/vaultReference";

export type VaultFormValues = {
  name: string;
  description: string;
  path: string;
  designTimePath: string;
  items: string[];
};

export const EMPTY_VAULT_FORM: VaultFormValues = {
  name: "",
  description: "",
  path: "",
  designTimePath: "",
  items: [],
};

export type VaultFormErrors = Partial<Record<"name" | "path" | "items", string>>;

/** Message keys (namespace `vault`) for what keeps the form from being sent. */
export const validateVaultForm = (values: VaultFormValues): VaultFormErrors => {
  const errors: VaultFormErrors = {};
  const name = values.name.trim();

  if (!name) {
    errors.name = "form.nameRequired";
  } else if (!isValidVaultName(name)) {
    errors.name = "form.nameInvalid";
  }
  if (!values.path.trim()) {
    errors.path = "form.pathRequired";
  }
  if (values.items.length === 0) {
    errors.items = "form.keysRequired";
  }
  return errors;
};

/** Empty optional fields are left out, so the conductor stores nothing for them. */
export const toVaultPayload = (values: VaultFormValues): VaultPayload => {
  const description = values.description.trim();
  const designTimePath = values.designTimePath.trim();
  return {
    name: values.name.trim(),
    ...(description ? { description } : {}),
    path: values.path.trim(),
    ...(designTimePath ? { designTimePath } : {}),
    items: values.items,
  };
};
