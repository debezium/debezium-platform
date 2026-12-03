import { screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { http, HttpResponse } from "msw";
import type { ReactNode } from "react";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { server } from "../__mocks__/server";
import { render } from "../__test__/unit/test-utils";
import { OidcBoundary } from "./OidcBoundary";

const auth = vi.hoisted(() => ({
  isLoading: false,
  isAuthenticated: true,
  activeNavigator: undefined as string | undefined,
  error: undefined as Error | undefined,
  user: {
    access_token: "access-1",
    expires_at: 1_700_000_000,
    profile: { name: "Alice Martin" },
    state: {},
  },
  signoutRedirect: vi.fn(() => Promise.resolve()),
  signinRedirect: vi.fn(() => Promise.resolve()),
  signinSilent: vi.fn(() => Promise.resolve(undefined)),
  removeUser: vi.fn(() => Promise.resolve()),
}));

vi.mock("react-oidc-context", () => ({
  AuthProvider: ({ children }: { children: ReactNode }) => children,
  useAuth: () => auth,
}));

vi.mock("../config", async (importOriginal) => {
  const actual = await importOriginal<typeof import("../config")>();
  return {
    ...actual,
    getOidcIssuer: () => "https://issuer.example/realms/dmp",
    getOidcClientId: () => "stage",
  };
});

type JsonBody = string | number | boolean | null | JsonBody[] | { [key: string]: JsonBody };

const caller = (body: { [key: string]: JsonBody }, status = 200) =>
  http.get("*/api/me", () => HttpResponse.json(body, { status }));

describe("signed-in session", () => {
  beforeEach(() => {
    auth.signoutRedirect.mockClear();
  });

  it("renders the application when the caller has permissions", async () => {
    server.use(
      caller({
        iamEnabled: true,
        username: "alice",
        email: "alice.martin@example.com",
        roles: ["editor"],
        permissions: ["pipeline:read"],
      })
    );

    render(
      <OidcBoundary>
        <p>pipeline list</p>
      </OidcBoundary>
    );

    expect(await screen.findByText("pipeline list")).toBeInTheDocument();
  });

  it("shows no access and signs out when the caller has no permissions", async () => {
    server.use(
      caller({
        iamEnabled: true,
        username: "alice",
        email: "alice.martin@example.com",
        roles: [],
        permissions: [],
      })
    );

    render(
      <OidcBoundary>
        <p>pipeline list</p>
      </OidcBoundary>
    );

    expect(await screen.findByText("No access assigned")).toBeInTheDocument();
    expect(screen.queryByText("pipeline list")).not.toBeInTheDocument();
    await userEvent.click(screen.getByRole("button", { name: "Sign out" }));
    expect(auth.signoutRedirect).toHaveBeenCalledTimes(1);
  });

  it("shows a mismatch when the issuer is set but the platform has identity off", async () => {
    server.use(caller({ iamEnabled: false, permissions: ["*"] }));

    render(
      <OidcBoundary>
        <p>pipeline list</p>
      </OidcBoundary>
    );

    expect(await screen.findByText("Sign-in is not available")).toBeInTheDocument();
    expect(screen.queryByText("pipeline list")).not.toBeInTheDocument();
  });

  it("shows an error when the caller cannot be loaded", async () => {
    server.use(caller({ message: "unavailable" }, 500));

    render(
      <OidcBoundary>
        <p>pipeline list</p>
      </OidcBoundary>
    );

    expect(await screen.findByText("Could not load your access")).toBeInTheDocument();
    expect(screen.queryByText("No access assigned")).not.toBeInTheDocument();
    expect(screen.queryByText("pipeline list")).not.toBeInTheDocument();
  });
});
