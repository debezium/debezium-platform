import { fireEvent, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { delay, http, HttpResponse } from "msw";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { render } from "../__test__/unit/test-utils";
import { server } from "../__mocks__/server";
import vaultsMock from "../__mocks__/data/Vaults.json";
import type { VaultEntry } from "../apis/types";
import { IdentityProvider, type Identity } from "../auth/identity";
import VaultTable from "./VaultTable";

const { mockNavigate, addNotification } = vi.hoisted(() => ({
  mockNavigate: vi.fn(),
  addNotification: vi.fn(),
}));

// Notifications are drawn by the application layout, which is not part of this test.
vi.mock("../appLayout/AppNotificationContext", async () => {
  const actual = await vi.importActual<typeof import("../appLayout/AppNotificationContext")>(
    "../appLayout/AppNotificationContext"
  );
  return { ...actual, useNotification: () => ({ addNotification }) };
});

vi.mock("react-router-dom", async () => {
  const actual = await vi.importActual("react-router-dom");
  return { ...actual, useNavigate: () => mockNavigate };
});

const vaults = vaultsMock as VaultEntry[];

// Someone who may read vaults but not change them, as an editor of pipelines does.
const vaultReader: Identity = {
  iamEnabled: true,
  status: "ready",
  displayName: "Alice Martin",
  roles: [],
  permissions: ["vault:read"],
};

const openActions = (rowName: string) => {
  const row = screen.getByRole("row", { name: new RegExp(rowName) });
  fireEvent.click(within(row).getByRole("button", { name: /kebab toggle|actions/i }));
};

describe("VaultTable", () => {
  beforeEach(() => {
    vi.clearAllMocks();
  });

  it("lists each vault with its paths and the names of its keys, and no value", () => {
    render(<VaultTable data={vaults} onClear={vi.fn()} />);

    expect(screen.getByRole("button", { name: "ecommerce" })).toBeInTheDocument();
    expect(screen.getByText("PostgreSQL ecommerce, dynamic role per pod")).toBeInTheDocument();
    expect(screen.getByText("db/ecommerce/creds/pipeline")).toBeInTheDocument();
    expect(screen.getByText("db/ecommerce/creds/conductor-metadata")).toBeInTheDocument();
    expect(screen.getByText("username")).toBeInTheDocument();
    expect(screen.getAllByText("password")).toHaveLength(2);

    // The second vault has no design-time path of its own and nothing refers to it.
    expect(screen.getByText("same as runtime")).toBeInTheDocument();
    expect(screen.getByText("Not used")).toBeInTheDocument();
  });

  it("says what a vault is used in", async () => {
    render(<VaultTable data={vaults} onClear={vi.fn()} />);

    fireEvent.click(screen.getByRole("button", { name: "2 resources" }));

    expect(await screen.findByText("orders-source")).toBeInTheDocument();
    expect(screen.getByText("mask-emails")).toBeInTheDocument();
  });

  it("shows and protects a vault used only by a connection", async () => {
    const connectionOnly: VaultEntry = {
      id: 4,
      name: "orders-credentials",
      path: "secret/data/orders",
      items: ["username", "password"],
      usedBy: {
        sources: [],
        destinations: [],
        transforms: [],
        connections: [{ id: 5, name: "orders-db" }],
      },
    };
    render(<VaultTable data={[connectionOnly]} onClear={vi.fn()} />);

    fireEvent.click(screen.getByRole("button", { name: "1 resource" }));
    expect(await screen.findByText("orders-db")).toBeInTheDocument();
    expect(screen.getByText("Connections")).toBeInTheDocument();

    openActions("orders-credentials");
    expect(await screen.findByRole("menuitem", { name: "Delete" })).toHaveAttribute(
      "aria-disabled",
      "true"
    );
  });

  it("shows a vault that only the settings of the platform refer to as in use", async () => {
    const offsets: VaultEntry = {
      id: 3,
      name: "offset-store",
      path: "secret/data/platform/offsets",
      items: ["username"],
      usedBy: { sources: [], destinations: [], transforms: [], platformSettings: true },
    };
    render(<VaultTable data={[offsets]} onClear={vi.fn()} />);

    expect(screen.queryByText("Not used")).not.toBeInTheDocument();
    fireEvent.click(screen.getByRole("button", { name: "Platform settings" }));
    expect(await screen.findByText(/offset store or the schema history/)).toBeInTheDocument();

    openActions("offset-store");
    expect(await screen.findByRole("menuitem", { name: "Delete" })).toHaveAttribute(
      "aria-disabled",
      "true"
    );
  });

  it("opens a vault from its name", () => {
    render(<VaultTable data={vaults} onClear={vi.fn()} />);

    fireEvent.click(screen.getByRole("button", { name: "kafka" }));

    expect(mockNavigate).toHaveBeenCalledWith("/vaults/2");
  });

  it("does not offer to delete a vault that is in use", async () => {
    render(<VaultTable data={vaults} onClear={vi.fn()} />);

    openActions("ecommerce");
    const deleteItem = await screen.findByRole("menuitem", { name: "Delete" });

    expect(deleteItem).toHaveAttribute("aria-disabled", "true");
    fireEvent.click(deleteItem);
    expect(screen.queryByText(/Type the vault name to confirm/)).not.toBeInTheDocument();
  });

  it("shows Edit and Delete inactive to a caller who cannot change vaults", async () => {
    render(
      <IdentityProvider value={vaultReader}>
        <VaultTable data={vaults} onClear={vi.fn()} />
      </IdentityProvider>
    );

    // "kafka" is not in use, so only the missing permission can stop the two actions.
    openActions("kafka");
    const editItem = await screen.findByRole("menuitem", { name: "Edit" });
    const deleteItem = await screen.findByRole("menuitem", { name: "Delete" });

    expect(editItem).toHaveAttribute("aria-disabled", "true");
    expect(deleteItem).toHaveAttribute("aria-disabled", "true");

    fireEvent.click(editItem);
    fireEvent.click(deleteItem);
    expect(mockNavigate).not.toHaveBeenCalled();
    expect(screen.queryByText(/Type the vault name to confirm/)).not.toBeInTheDocument();

    await userEvent.hover(deleteItem);
    expect(await screen.findByRole("tooltip")).toHaveTextContent("vault:write");
  });

  it("deletes an unused vault once its name is typed", async () => {
    const deleted = vi.fn();
    server.use(
      http.delete("*/api/vaults/2", () => {
        deleted();
        return new HttpResponse(null, { status: 204 });
      })
    );
    render(<VaultTable data={vaults} onClear={vi.fn()} />);

    openActions("kafka");
    fireEvent.click(await screen.findByRole("menuitem", { name: "Delete" }));

    const confirm = await screen.findByRole("button", { name: "Delete" });
    expect(confirm).toBeDisabled();

    fireEvent.change(screen.getByLabelText("delete name"), { target: { value: "kafka" } });
    expect(confirm).toBeEnabled();
    fireEvent.click(confirm);

    await waitFor(() => expect(deleted).toHaveBeenCalled());
    await waitFor(() =>
      expect(addNotification).toHaveBeenCalledWith(
        "success",
        "Delete successful",
        expect.stringContaining("kafka")
      )
    );
  });

  it("names the delete dialog after its title", async () => {
    render(<VaultTable data={vaults} onClear={vi.fn()} />);

    openActions("kafka");
    fireEvent.click(await screen.findByRole("menuitem", { name: "Delete" }));

    expect(await screen.findByRole("dialog", { name: /kafka/ })).toBeInTheDocument();
  });

  it("sends one delete when the user confirms twice", async () => {
    const deleted = vi.fn();
    server.use(
      http.delete("*/api/vaults/2", async () => {
        deleted();
        await delay(100);
        return new HttpResponse(null, { status: 204 });
      })
    );
    render(<VaultTable data={vaults} onClear={vi.fn()} />);

    openActions("kafka");
    fireEvent.click(await screen.findByRole("menuitem", { name: "Delete" }));
    const nameField = await screen.findByLabelText("delete name");
    fireEvent.change(nameField, { target: { value: "kafka" } });

    const confirm = screen.getByRole("button", { name: "Delete" });
    fireEvent.click(confirm);
    // A second click, and Enter in the name field, while the first delete is under way.
    fireEvent.click(confirm);
    fireEvent.submit(nameField.closest("form") as HTMLFormElement);

    await waitFor(() =>
      expect(addNotification).toHaveBeenCalledWith(
        "success",
        "Delete successful",
        expect.stringContaining("kafka")
      )
    );
    expect(deleted).toHaveBeenCalledTimes(1);
  });

  it("shows the conductor's reason when a delete is refused", async () => {
    server.use(
      http.delete("*/api/vaults/2", () =>
        HttpResponse.json(
          { error: "The vault cannot be deleted while it is in use by: source 'late-binding'." },
          { status: 409 }
        )
      )
    );
    render(<VaultTable data={vaults} onClear={vi.fn()} />);

    openActions("kafka");
    fireEvent.click(await screen.findByRole("menuitem", { name: "Delete" }));
    fireEvent.change(await screen.findByLabelText("delete name"), { target: { value: "kafka" } });
    fireEvent.click(screen.getByRole("button", { name: "Delete" }));

    await waitFor(() =>
      expect(addNotification).toHaveBeenCalledWith(
        "danger",
        "Delete failed",
        expect.stringContaining("in use by: source 'late-binding'")
      )
    );
  });

  it("names the missing write permission when a delete is forbidden", async () => {
    server.use(
      http.delete("*/api/vaults/2", () =>
        HttpResponse.json({ error: "Forbidden" }, { status: 403 })
      )
    );
    render(<VaultTable data={vaults} onClear={vi.fn()} />);

    openActions("kafka");
    fireEvent.click(await screen.findByRole("menuitem", { name: "Delete" }));
    fireEvent.change(await screen.findByLabelText("delete name"), { target: { value: "kafka" } });
    fireEvent.click(screen.getByRole("button", { name: "Delete" }));

    await waitFor(() =>
      expect(addNotification).toHaveBeenCalledWith(
        "danger",
        "Delete failed",
        "Changing vaults needs the permission vault:write."
      )
    );
  });

  it("offers to clear the search when nothing matches", () => {
    const onClear = vi.fn();
    render(<VaultTable data={[]} onClear={onClear} />);

    fireEvent.click(screen.getByRole("button", { name: /clear/i }));

    expect(onClear).toHaveBeenCalled();
  });
});
