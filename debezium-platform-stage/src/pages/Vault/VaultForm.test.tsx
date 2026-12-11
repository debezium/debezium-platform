import { fireEvent, screen } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import { render } from "../../__test__/unit/test-utils";
import { IdentityProvider, type Identity } from "../../auth/identity";
import VaultForm from "./VaultForm";
import { EMPTY_VAULT_FORM, type VaultFormValues } from "./vaultFormModel";

const filled: VaultFormValues = {
  name: "ecommerce",
  description: "PostgreSQL ecommerce",
  path: "db/ecommerce/creds/pipeline",
  designTimePath: "",
  items: ["username", "password"],
};

const renderForm = (overrides: Partial<React.ComponentProps<typeof VaultForm>> = {}) => {
  const onSubmit = vi.fn();
  const onCancel = vi.fn();
  render(
    <VaultForm
      initialValues={EMPTY_VAULT_FORM}
      submitLabel="Add vault"
      isSubmitting={false}
      onSubmit={onSubmit}
      onCancel={onCancel}
      {...overrides}
    />
  );
  return { onSubmit, onCancel };
};

const type = (label: string, value: string) =>
  fireEvent.change(screen.getByLabelText(label), { target: { value } });

describe("VaultForm", () => {
  it("sends the name, the path and the keys that were typed", () => {
    const { onSubmit } = renderForm();

    type("Name", "ecommerce");
    type("Runtime path", "db/ecommerce/creds/pipeline");
    type("Add a key", "username");
    fireEvent.click(screen.getByRole("button", { name: "Add key" }));
    type("Add a key", "password");
    fireEvent.keyDown(screen.getByLabelText("Add a key"), { key: "Enter" });

    fireEvent.click(screen.getByRole("button", { name: "Add vault" }));

    expect(onSubmit).toHaveBeenCalledWith({
      name: "ecommerce",
      path: "db/ecommerce/creds/pipeline",
      items: ["username", "password"],
    });
  });

  it("counts a key that was typed but not added when the form is sent", () => {
    const { onSubmit } = renderForm({ initialValues: { ...filled, items: ["username"] } });

    type("Add a key", "password");
    fireEvent.click(screen.getByRole("button", { name: "Add vault" }));

    expect(onSubmit).toHaveBeenCalledWith(
      expect.objectContaining({ items: ["username", "password"] })
    );
  });

  it("does not send an empty form and says what is missing", () => {
    const { onSubmit } = renderForm();

    fireEvent.click(screen.getByRole("button", { name: "Add vault" }));

    expect(onSubmit).not.toHaveBeenCalled();
    expect(screen.getByText("A name is required.")).toBeInTheDocument();
    expect(screen.getByText("A runtime path is required.")).toBeInTheDocument();
    expect(screen.getByText("Add at least one key.")).toBeInTheDocument();
  });

  it("refuses a name a reference cannot carry", () => {
    const { onSubmit } = renderForm({ initialValues: { ...filled, name: "prod/postgres" } });

    fireEvent.click(screen.getByRole("button", { name: "Add vault" }));

    expect(onSubmit).not.toHaveBeenCalled();
    expect(screen.getByText(/starting and ending with a letter or a digit/)).toBeInTheDocument();
  });

  it("adds a key once and removes it again", () => {
    renderForm({ initialValues: filled });

    type("Add a key", "username");
    fireEvent.keyDown(screen.getByLabelText("Add a key"), { key: "Enter" });
    expect(screen.getAllByText("username")).toHaveLength(1);

    fireEvent.click(screen.getByRole("button", { name: "Remove key password" }));
    expect(screen.queryByText("password")).not.toBeInTheDocument();
  });

  it("shows the references to copy once the vault has a name and a key", () => {
    renderForm();

    expect(
      screen.getByText("Give the vault a name and at least one key to see its references.")
    ).toBeInTheDocument();

    type("Name", "ecommerce");
    type("Add a key", "password");
    fireEvent.keyDown(screen.getByLabelText("Add a key"), { key: "Enter" });

    expect(screen.getByDisplayValue("${vault::ecommerce/password}")).toBeInTheDocument();
  });

  it("keeps the name fixed while the vault is in use, and says why", () => {
    renderForm({ initialValues: filled, nameLocked: true, submitLabel: "Save changes" });

    expect(screen.getByLabelText("Name")).toHaveAttribute("readonly");
    expect(
      screen.getByText("The name cannot change while the vault is in use: references carry it.")
    ).toBeInTheDocument();
  });

  it("shows what the conductor answered when it refused the save", () => {
    renderForm({
      initialValues: filled,
      submitError: "The keys [password] of vault 'ecommerce' cannot be removed while they are in use",
    });

    expect(screen.getByText("The vault could not be saved")).toBeInTheDocument();
    expect(screen.getByText(/cannot be removed while they are in use/)).toBeInTheDocument();
  });

  it("keeps the save button visible but inactive without the write permission", async () => {
    const vaultReader: Identity = {
      iamEnabled: true,
      status: "ready",
      displayName: "Alice Martin",
      roles: [],
      permissions: ["vault:read"],
    };
    const onSubmit = vi.fn();
    render(
      <IdentityProvider value={vaultReader}>
        <VaultForm
          initialValues={filled}
          submitLabel="Save changes"
          isSubmitting={false}
          onSubmit={onSubmit}
          onCancel={vi.fn()}
        />
      </IdentityProvider>
    );

    const save = screen.getByRole("button", { name: "Save changes" });
    expect(save).toHaveAttribute("aria-disabled", "true");

    fireEvent.click(save);
    expect(onSubmit).not.toHaveBeenCalled();

    fireEvent.mouseEnter(save);
    expect(await screen.findByRole("tooltip")).toHaveTextContent("vault:write");
  });

  it("goes back without sending anything on cancel", () => {
    const { onSubmit, onCancel } = renderForm({ initialValues: filled });

    fireEvent.click(screen.getByRole("button", { name: "Cancel" }));

    expect(onCancel).toHaveBeenCalled();
    expect(onSubmit).not.toHaveBeenCalled();
  });
});
