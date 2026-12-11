import { fireEvent, screen, waitFor } from "@testing-library/react";
import { http, HttpResponse } from "msw";
import { Route, Routes } from "react-router-dom";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { render } from "../../__test__/unit/test-utils";
import { server } from "../../__mocks__/server";
import { EditVault } from "./EditVault";

const { mockNavigate, addNotification } = vi.hoisted(() => ({
  mockNavigate: vi.fn(),
  addNotification: vi.fn(),
}));

// Notifications are drawn by the application layout, which is not part of this test.
vi.mock("../../appLayout/AppNotificationContext", async () => {
  const actual = await vi.importActual<typeof import("../../appLayout/AppNotificationContext")>(
    "../../appLayout/AppNotificationContext"
  );
  return { ...actual, useNotification: () => ({ addNotification }) };
});

vi.mock("react-router-dom", async () => {
  const actual = await vi.importActual("react-router-dom");
  return { ...actual, useNavigate: () => mockNavigate };
});

const renderAt = (vaultId: number) =>
  render(
    <Routes>
      <Route path="/vaults/:vaultId" element={<EditVault />} />
    </Routes>,
    { initialEntries: [`/vaults/${vaultId}`] }
  );

describe("EditVault page", () => {
  beforeEach(() => {
    vi.clearAllMocks();
  });

  it("loads the vault into the form", async () => {
    renderAt(2);

    expect(await screen.findByDisplayValue("kafka")).toBeInTheDocument();
    expect(screen.getByDisplayValue("secret/data/kafka")).toBeInTheDocument();
    // The settings every vault shares are shown with the form.
    expect(screen.getByText("http://openbao.openbao.svc.cluster.local:8200")).toBeInTheDocument();
    expect(screen.getByDisplayValue("${vault::kafka/password}")).toBeInTheDocument();
    expect(screen.getByLabelText("Name")).not.toHaveAttribute("readonly");
  });

  it("keeps the name of a vault in use fixed", async () => {
    renderAt(1);

    expect(await screen.findByDisplayValue("ecommerce")).toBeInTheDocument();
    expect(screen.getByLabelText("Name")).toHaveAttribute("readonly");
  });

  it("saves the changed path and goes back to the list", async () => {
    let received: unknown;
    server.use(
      http.put("*/api/vaults/2", async ({ request }) => {
        received = await request.json();
        return HttpResponse.json({
          id: 2,
          ...(received as object),
          usedBy: { sources: [], destinations: [], transforms: [] },
        });
      })
    );
    renderAt(2);
    await screen.findByDisplayValue("kafka");

    fireEvent.change(screen.getByLabelText("Runtime path"), {
      target: { value: "secret/data/kafka-v2" },
    });
    fireEvent.click(screen.getByRole("button", { name: "Save changes" }));

    await waitFor(() => expect(mockNavigate).toHaveBeenCalledWith("/vaults"));
    expect(received).toEqual({ name: "kafka", path: "secret/data/kafka-v2", items: ["password"] });
    expect(addNotification).toHaveBeenCalledWith(
      "success",
      "Edit successful",
      expect.stringContaining("kafka")
    );
  });

  it("shows the conductor's reason when a key in use is removed", async () => {
    server.use(
      http.put("*/api/vaults/1", () =>
        HttpResponse.json(
          {
            error:
              "The keys [password] of vault 'ecommerce' cannot be removed while they are in use by: source 'orders-source'.",
          },
          { status: 409 }
        )
      )
    );
    renderAt(1);
    await screen.findByDisplayValue("ecommerce");

    fireEvent.click(screen.getByRole("button", { name: "Remove key password" }));
    fireEvent.click(screen.getByRole("button", { name: "Save changes" }));

    expect(await screen.findByText("The vault could not be saved")).toBeInTheDocument();
    expect(screen.getByText(/in use by: source 'orders-source'/)).toBeInTheDocument();
    expect(mockNavigate).not.toHaveBeenCalled();
  });

  it("keeps the name fixed for a vault the settings of the platform refer to", async () => {
    server.use(
      http.get("*/api/vaults/2", () =>
        HttpResponse.json({
          id: 2,
          name: "kafka",
          path: "secret/data/kafka",
          items: ["password"],
          usedBy: { sources: [], destinations: [], transforms: [], platformSettings: true },
        })
      )
    );
    renderAt(2);

    expect(await screen.findByDisplayValue("kafka")).toBeInTheDocument();
    expect(screen.getByLabelText("Name")).toHaveAttribute("readonly");
  });

  it("does not load the vault when the page is opened by its address while vaults are off", async () => {
    const loaded = vi.fn();
    server.use(
      http.get("*/api/vaults/settings", () => HttpResponse.json({ enabled: false })),
      http.get("*/api/vaults/2", () => {
        loaded();
        return HttpResponse.json({ error: "not expected" }, { status: 500 });
      })
    );
    renderAt(2);

    expect(await screen.findByText("Vault integration is not enabled")).toBeInTheDocument();
    expect(screen.queryByLabelText("Name")).not.toBeInTheDocument();
    expect(loaded).not.toHaveBeenCalled();
  });

  it("says so when the vault does not exist", async () => {
    renderAt(404);

    expect(await screen.findByText("The vault could not be loaded")).toBeInTheDocument();
  });
});
