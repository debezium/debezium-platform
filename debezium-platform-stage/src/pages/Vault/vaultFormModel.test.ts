import { describe, expect, it } from "vitest";
import { EMPTY_VAULT_FORM, toVaultPayload, validateVaultForm } from "./vaultFormModel";

const complete = {
  name: "ecommerce",
  description: "",
  path: "db/ecommerce/creds/pipeline",
  designTimePath: "",
  items: ["username", "password"],
};

describe("validateVaultForm", () => {
  it("accepts a name, a path and at least one key", () => {
    expect(validateVaultForm(complete)).toEqual({});
  });

  it("asks for a name, a path and a key on an empty form", () => {
    expect(validateVaultForm(EMPTY_VAULT_FORM)).toEqual({
      name: "form.nameRequired",
      path: "form.pathRequired",
      items: "form.keysRequired",
    });
  });

  it("refuses a name a reference cannot carry", () => {
    expect(validateVaultForm({ ...complete, name: "prod/postgres" })).toEqual({
      name: "form.nameInvalid",
    });
  });

  it.each(["prod_postgres", "Kafka"])("refuses the name %s, which would clash as a variable", (name) => {
    expect(validateVaultForm({ ...complete, name })).toEqual({ name: "form.nameInvalid" });
  });

  it("treats a path of spaces as missing", () => {
    expect(validateVaultForm({ ...complete, path: "   " })).toEqual({ path: "form.pathRequired" });
  });
});

describe("toVaultPayload", () => {
  it("trims the values and leaves empty optional fields out", () => {
    expect(toVaultPayload({ ...complete, name: " ecommerce ", path: " db/ecommerce/creds/pipeline " })).toEqual({
      name: "ecommerce",
      path: "db/ecommerce/creds/pipeline",
      items: ["username", "password"],
    });
  });

  it("carries the description and the design-time path when given", () => {
    expect(
      toVaultPayload({
        ...complete,
        description: " PostgreSQL ecommerce ",
        designTimePath: " db/ecommerce/creds/conductor-metadata ",
      })
    ).toEqual({
      name: "ecommerce",
      description: "PostgreSQL ecommerce",
      path: "db/ecommerce/creds/pipeline",
      designTimePath: "db/ecommerce/creds/conductor-metadata",
      items: ["username", "password"],
    });
  });
});
