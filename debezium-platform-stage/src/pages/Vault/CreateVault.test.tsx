import { fireEvent, screen, waitFor } from "@testing-library/react";
import { http, HttpResponse } from "msw";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { render } from "../../__test__/unit/test-utils";
import { server } from "../../__mocks__/server";
import { CreateVault } from "./CreateVault";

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

// The page first asks the conductor whether vaults are enabled, then shows the form.
const fillAndSubmit = async (key = "password") => {
  fireEvent.change(await screen.findByLabelText("Name"), { target: { value: "ecommerce" } });
  fireEvent.change(screen.getByLabelText("Runtime path"), {
    target: { value: "db/ecommerce/creds/pipeline" },
  });
  fireEvent.change(screen.getByLabelText("Add a key"), { target: { value: key } });
  fireEvent.keyDown(screen.getByLabelText("Add a key"), { key: "Enter" });
  fireEvent.click(screen.getByRole("button", { name: "Add vault" }));
};

describe("CreateVault page", () => {
  beforeEach(() => {
    vi.clearAllMocks();
  });

  it("registers the vault and goes back to the list", async () => {
    let received: unknown;
    server.use(
      http.post("*/api/vaults", async ({ request }) => {
        received = await request.json();
        return HttpResponse.json(
          { id: 9, ...(received as object), usedBy: { sources: [], destinations: [], transforms: [] } },
          { status: 201 }
        );
      })
    );
    render(<CreateVault />);

    await fillAndSubmit();

    await waitFor(() => expect(mockNavigate).toHaveBeenCalledWith("/vaults"));
    expect(received).toEqual({
      name: "ecommerce",
      path: "db/ecommerce/creds/pipeline",
      items: ["password"],
    });
    expect(addNotification).toHaveBeenCalledWith(
      "success",
      "Create successful",
      expect.stringContaining("ecommerce")
    );
  });

  it("stays on the form and shows the conductor's reason when the save is refused", async () => {
    server.use(
      http.post("*/api/vaults", () =>
        HttpResponse.json({ error: "A vault named 'ecommerce' already exists" }, { status: 409 })
      )
    );
    render(<CreateVault />);

    await fillAndSubmit();

    expect(await screen.findByText("The vault could not be saved")).toBeInTheDocument();
    expect(screen.getByText(/already exists/)).toBeInTheDocument();
    expect(mockNavigate).not.toHaveBeenCalled();
  });

  it("names the missing permission to a user who may not change vaults", async () => {
    server.use(
      http.post("*/api/vaults", () => HttpResponse.json({ error: "Forbidden" }, { status: 403 }))
    );
    render(<CreateVault />);

    await fillAndSubmit();

    expect(await screen.findByText(/vault:write/)).toBeInTheDocument();
    expect(mockNavigate).not.toHaveBeenCalled();
  });

  it("shows the conductor's rule when it does not accept a key", async () => {
    // The body the conductor answers a failed validation with.
    server.use(
      http.post("*/api/vaults", () =>
        HttpResponse.json(
          {
            title: "Constraint Violation",
            status: 400,
            violations: [
              {
                field: "post.request.items[0].<list element>",
                message: "must not contain a brace or a control character: a reference could not name it",
              },
            ],
          },
          { status: 400 }
        )
      )
    );
    render(<CreateVault />);

    await fillAndSubmit("pass}word");

    expect(await screen.findByText(/must not contain a brace/)).toBeInTheDocument();
    expect(mockNavigate).not.toHaveBeenCalled();
  });

  it("shows the settings every vault shares beside the form", async () => {
    render(<CreateVault />);

    expect(await screen.findByText("http://openbao.openbao.svc.cluster.local:8200")).toBeInTheDocument();
    expect(screen.getByText("pipeline")).toBeInTheDocument();
    expect(screen.getByText("kubernetes-prod")).toBeInTheDocument();
    expect(screen.getByLabelText("Name")).toBeInTheDocument();
  });

  it("goes back to the list on cancel", async () => {
    render(<CreateVault />);

    fireEvent.click(await screen.findByRole("button", { name: "Cancel" }));

    expect(mockNavigate).toHaveBeenCalledWith("/vaults");
  });

  it("shows no form when the page is opened by its address while vaults are off", async () => {
    server.use(http.get("*/api/vaults/settings", () => HttpResponse.json({ enabled: false })));
    render(<CreateVault />);

    expect(await screen.findByText("Vault integration is not enabled")).toBeInTheDocument();
    expect(screen.queryByLabelText("Name")).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Add vault" })).not.toBeInTheDocument();
  });

  it("shows no form to a user who may not read vaults", async () => {
    server.use(
      http.get("*/api/vaults/settings", () => HttpResponse.json({ error: "Forbidden" }, { status: 403 }))
    );
    render(<CreateVault />);

    expect(await screen.findByText("You do not have access to vaults")).toBeInTheDocument();
    expect(screen.queryByLabelText("Name")).not.toBeInTheDocument();
  });
});
