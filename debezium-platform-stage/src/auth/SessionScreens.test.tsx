import { screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { http, HttpResponse } from "msw";
import { describe, expect, it, vi } from "vitest";
import { server } from "../__mocks__/server";
import { AppLayout } from "../appLayout/AppLayout";
import { render } from "../__test__/unit/test-utils";
import { IdentityProvider, OPEN_ACCESS, type Identity } from "./identity";
import { OidcBoundary } from "./OidcBoundary";
import { NoAccess, PermissionDenied } from "./SessionScreens";

const { mockNavigate } = vi.hoisted(() => ({
  mockNavigate: vi.fn(),
}));

vi.mock("react-router-dom", async () => {
  const actual = await vi.importActual<typeof import("react-router-dom")>("react-router-dom");
  return {
    ...actual,
    useNavigate: () => mockNavigate,
  };
});

vi.mock("../config", async (importOriginal) => {
  const actual = await importOriginal<typeof import("../config")>();
  return {
    ...actual,
    getOidcIssuer: () => "",
    getOidcClientId: () => "",
  };
});

const signedIn = (overrides: Partial<Identity> = {}): Identity => ({
  ...OPEN_ACCESS,
  iamEnabled: true,
  status: "no-access",
  displayName: "Alice Martin",
  email: "alice.martin@example.com",
  permissions: [],
  signOut: vi.fn(),
  ...overrides,
});

describe("session screens", () => {
  it("explains a signed-in user with no role and offers sign out", async () => {
    const identity = signedIn();
    render(
      <IdentityProvider value={identity}>
        <NoAccess />
      </IdentityProvider>
    );

    expect(screen.getByText("No access assigned")).toBeInTheDocument();
    expect(screen.getByText(/alice.martin@example.com/)).toBeInTheDocument();
    expect(document.querySelector(".pf-v6-c-background-image")).toBeInTheDocument();
    await userEvent.click(screen.getByRole("button", { name: "Sign out" }));
    expect(identity.signOut).toHaveBeenCalledTimes(1);
  });

  it("names the permission a direct visit is missing and offers a way home", async () => {
    mockNavigate.mockClear();
    render(
      <IdentityProvider value={signedIn({ status: "ready", permissions: ["alert:read"] })}>
        <PermissionDenied permission="source:read" />
      </IdentityProvider>
    );

    expect(screen.getByText(/source:read/)).toBeInTheDocument();
    expect(document.querySelector(".pf-v6-c-background-image")).not.toBeInTheDocument();
    await userEvent.click(screen.getByRole("button", { name: "Go to home" }));
    expect(mockNavigate).toHaveBeenCalledWith("/");
  });

  it("renders the application when no issuer is configured", () => {
    render(
      <OidcBoundary>
        <p>pipeline list</p>
      </OidcBoundary>
    );
    expect(screen.getByText("pipeline list")).toBeInTheDocument();
  });

  it("keeps a reader inside the shell and names the missing permission", async () => {
    server.use(
      http.get("*/api/alerts/status", () =>
        HttpResponse.json({
          totalFiring: 0,
          totalPending: 0,
          firingBySeverity: { CRITICAL: 0, WARNING: 0, INFO: 0 },
          activeAlerts: [],
        })
      )
    );

    render(
      <IdentityProvider
        value={signedIn({
          status: "ready",
          permissions: ["alert:read"],
          roles: ["viewer"],
          signOut: vi.fn(),
        })}
      >
        <AppLayout>
          <p>source page</p>
        </AppLayout>
      </IdentityProvider>,
      { initialEntries: ["/source"] }
    );

    expect(await screen.findByText(/source:read/)).toBeInTheDocument();
    expect(screen.queryByText("source page")).not.toBeInTheDocument();
  });
});
