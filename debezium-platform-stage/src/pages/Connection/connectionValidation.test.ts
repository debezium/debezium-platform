import type { TFunction } from "i18next";
import { describe, expect, it, vi } from "vitest";
import { validationAllowsSave } from "./connectionValidation";

const t = ((key: string) => key) as TFunction;

describe("validationAllowsSave", () => {
  it("allows a valid connection", () => {
    const notify = vi.fn();

    expect(validationAllowsSave({ valid: true }, notify, t)).toBe(true);
    expect(notify).toHaveBeenCalledWith("success", "Validation successful", expect.any(String));
  });

  it("allows saving when the conductor could not read the credentials", () => {
    const notify = vi.fn();

    expect(
      validationAllowsSave(
        { valid: false, errorType: "CREDENTIALS_NOT_READ", message: "store unavailable" },
        notify,
        t
      )
    ).toBe(true);
    expect(notify).toHaveBeenCalledWith(
      "info",
      "connection:vaultReference.notValidatedTitle",
      "connection:vaultReference.notValidatedDescription"
    );
  });

  it("rejects a referenced value that is definitely missing", () => {
    const notify = vi.fn();

    expect(
      validationAllowsSave(
        { valid: false, errorType: "CREDENTIALS_NOT_FOUND", message: "password is missing" },
        notify,
        t
      )
    ).toBe(false);
    expect(notify).toHaveBeenCalledWith(
      "danger",
      "Connection validation failed",
      "CREDENTIALS_NOT_FOUND: password is missing"
    );
  });

  it("rejects a failed connection check", () => {
    const notify = vi.fn();

    expect(
      validationAllowsSave(
        { valid: false, errorType: "CONNECTION_ERROR", message: "authentication failed" },
        notify,
        t
      )
    ).toBe(false);
    expect(notify).toHaveBeenCalledWith("danger", "Connection validation failed", expect.any(String));
  });
});
