import { fireEvent, screen } from "@testing-library/react";
import { http, HttpResponse } from "msw";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { render } from "../../__test__/unit/test-utils";
import { server } from "../../__mocks__/server";
import { Vaults } from "./Vaults";

const { mockNavigate } = vi.hoisted(() => ({ mockNavigate: vi.fn() }));

vi.mock("react-router-dom", async () => {
  const actual = await vi.importActual("react-router-dom");
  return { ...actual, useNavigate: () => mockNavigate };
});

const settings = (body: Record<string, unknown>, status = 200) =>
  http.get("*/api/vaults/settings", () => HttpResponse.json(body, { status }));

describe("Vaults page", () => {
  beforeEach(() => {
    vi.clearAllMocks();
  });

  it("lists the vaults and the settings they share", async () => {
    render(<Vaults />);

    expect(await screen.findByRole("button", { name: "ecommerce" })).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "kafka" })).toBeInTheDocument();
    expect(screen.getByText("http://openbao.openbao.svc.cluster.local:8200")).toBeInTheDocument();
    expect(screen.getByText("pipeline")).toBeInTheDocument();
    expect(screen.getByText("kubernetes-prod")).toBeInTheDocument();
    expect(screen.getByText("openbao")).toBeInTheDocument();
    expect(screen.getByText("conductor")).toBeInTheDocument();
    expect(screen.getByText("2 Items")).toBeInTheDocument();
  });

  it("says when the platform does not read the secret store itself", async () => {
    server.use(
      settings({
        enabled: true,
        address: "http://openbao.openbao.svc.cluster.local:8200",
        authRole: "pipeline",
        authMount: "kubernetes",
        audience: "openbao",
        designTime: { enabled: false, authRole: null },
      }),
    );
    render(<Vaults />);

    expect(await screen.findByText("the platform does not read the secret store")).toBeInTheDocument();
  });

  it("says the same for a conductor that does not tell", async () => {
    server.use(
      settings({ enabled: true, address: "http://store:8200", authRole: "pipeline", authMount: "kubernetes", audience: "openbao" }),
    );
    render(<Vaults />);

    expect(await screen.findByText("the platform does not read the secret store")).toBeInTheDocument();
  });

  it("finds a vault by its name", async () => {
    render(<Vaults />);
    await screen.findByRole("button", { name: "ecommerce" });

    fireEvent.change(screen.getByLabelText("Search vaults by name"), { target: { value: "KAF" } });

    expect(screen.queryByRole("button", { name: "ecommerce" })).not.toBeInTheDocument();
    expect(screen.getByRole("button", { name: "kafka" })).toBeInTheDocument();
    expect(screen.getByText("1 of 2 Items")).toBeInTheDocument();
  });

  it("goes to the add page", async () => {
    render(<Vaults />);
    await screen.findByRole("button", { name: "ecommerce" });

    fireEvent.click(screen.getByRole("button", { name: "Add vault" }));

    expect(mockNavigate).toHaveBeenCalledWith("/vaults/create_vault");
  });

  it("invites to add the first vault when none is registered", async () => {
    server.use(http.get("*/api/vaults", () => HttpResponse.json([])));
    render(<Vaults />);

    expect(await screen.findByText("No vault available")).toBeInTheDocument();
    fireEvent.click(screen.getByRole("button", { name: "Add vault" }));
    expect(mockNavigate).toHaveBeenCalledWith("/vaults/create_vault");
  });

  it("says that the integration is off, and asks for no vault", async () => {
    const listed = vi.fn();
    server.use(
      settings({ enabled: false, address: null, authRole: null, audience: "openbao" }),
      http.get("*/api/vaults", () => {
        listed();
        return HttpResponse.json([]);
      })
    );
    render(<Vaults />);

    expect(await screen.findByText("Vault integration is not enabled")).toBeInTheDocument();
    expect(screen.getByText(/pipeline\.vault\.enabled/)).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Add vault" })).not.toBeInTheDocument();
    expect(listed).not.toHaveBeenCalled();
  });

  it("names the missing permission to a user who may not read vaults", async () => {
    server.use(settings({ error: "Forbidden" }, 403));
    render(<Vaults />);

    expect(await screen.findByText("You do not have access to vaults")).toBeInTheDocument();
    expect(screen.getByText(/vault:read/)).toBeInTheDocument();
  });

  it("offers to try again when the conductor cannot be reached", async () => {
    server.use(settings({ error: "boom" }, 500));
    render(<Vaults />);

    expect(await screen.findByText("Failed to load Vaults")).toBeInTheDocument();
  });
});
