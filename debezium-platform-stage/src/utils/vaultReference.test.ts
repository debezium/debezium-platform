import { describe, expect, it } from "vitest";
import { ApiRequestError } from "../apis/client";
import {
  completeReference,
  credentialsNotReadReason,
  isValidVaultName,
  matchesTypedReference,
  openReferenceAt,
  vaultReference,
} from "./vaultReference";

describe("vaultReference", () => {
  it("writes the expression a configuration value holds", () => {
    expect(vaultReference("ecommerce", "password")).toBe("${vault::ecommerce/password}");
    expect(vaultReference("prod-postgres", "user_name")).toBe("${vault::prod-postgres/user_name}");
  });
});

describe("isValidVaultName", () => {
  it.each(["ecommerce", "prod-postgres", "a", "a1", "kafka2", "2nd-site"])(
    "accepts %s",
    (name) => {
      expect(isValidVaultName(name)).toBe(true);
    }
  );

  it.each([
    "",
    "prod/postgres",
    "prod.postgres",
    "prod postgres",
    "-postgres",
    "postgres-",
    "${x}",
    "prod_postgres",
    "Kafka",
  ])(
    "refuses %j",
    (name) => {
      expect(isValidVaultName(name)).toBe(false);
    }
  );
});

describe("credentialsNotReadReason", () => {
  const failure = (status: number, message: string) =>
    new ApiRequestError({
      kind: "http",
      status,
      statusText: "",
      body: null,
      contentType: "application/json",
      parsedJson: true,
      text: "",
      message,
    });

  it("gives the reason the conductor sent with a conflict", () => {
    expect(credentialsNotReadReason(failure(409, "The platform could not read the credentials of vault 'db'."))).toBe(
      "The platform could not read the credentials of vault 'db'."
    );
  });

  it("gives none for another failure", () => {
    expect(credentialsNotReadReason(failure(500, "An unexpected error happened"))).toBeUndefined();
    expect(credentialsNotReadReason(new Error("network"))).toBeUndefined();
    expect(credentialsNotReadReason(null)).toBeUndefined();
  });
});

describe("openReferenceAt", () => {
  it("finds the reference being typed and what was typed after ${", () => {
    expect(openReferenceAt("${", 2)).toEqual({ start: 0, typed: "" });
    expect(openReferenceAt("${vault::eco", 12)).toEqual({ start: 0, typed: "vault::eco" });
  });

  it("finds it inside a longer value, up to the caret", () => {
    const value = 'password="${ka" user="x"';
    expect(openReferenceAt(value, 14)).toEqual({ start: 10, typed: "ka" });
  });

  it("finds nothing in a plain value, nor once the expression is closed", () => {
    expect(openReferenceAt("postgres", 8)).toBeUndefined();
    expect(openReferenceAt("$", 1)).toBeUndefined();
    expect(openReferenceAt("${vault::kafka/password}", 24)).toBeUndefined();
    expect(openReferenceAt("${vault::kafka/password} and more", 30)).toBeUndefined();
  });

  it("looks at the expression the caret is in, not at one closed before it", () => {
    expect(openReferenceAt("${vault::a/b}:${k", 17)).toEqual({ start: 14, typed: "k" });
  });
});

describe("matchesTypedReference", () => {
  const option = {
    vault: "ecommerce",
    key: "password",
    reference: "${vault::ecommerce/password}",
  };

  it.each(["", "v", "vault::", "vault::ecom", "vault::ecommerce/pass", "ecom", "pass", "PASS", "ecommerce/p"])(
    "offers the reference when %j is typed",
    (typed) => {
      expect(matchesTypedReference(option, typed)).toBe(true);
    }
  );

  it.each(["kafka", "vault::kafka", "env::", "ecommerce/user"])(
    "does not offer it when %j is typed",
    (typed) => {
      expect(matchesTypedReference(option, typed)).toBe(false);
    }
  );
});

describe("completeReference", () => {
  it("puts the reference in place of what was typed and keeps the rest", () => {
    expect(completeReference('password="${ka" user="x"', 10, 14, "${vault::kafka/password}")).toEqual({
      value: 'password="${vault::kafka/password}" user="x"',
      caret: 34,
    });
  });

  it("takes the place of a closing brace that is already there", () => {
    expect(completeReference("${kaf}", 0, 5, "${vault::kafka/password}")).toEqual({
      value: "${vault::kafka/password}",
      caret: 24,
    });
    expect(completeReference('a="${ka word}" b', 3, 7, "${vault::kafka/password}").value).toBe(
      'a="${vault::kafka/password}" b'
    );
  });

  it("leaves the brace of a later expression alone", () => {
    expect(completeReference("${ka and ${vault::x/y}", 0, 4, "${vault::kafka/password}").value).toBe(
      "${vault::kafka/password} and ${vault::x/y}"
    );
  });
});
