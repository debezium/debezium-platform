import { act, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { http, HttpResponse } from "msw";
import type { WebStorageStateStore } from "oidc-client-ts";
import { StrictMode, type ReactNode } from "react";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { server } from "../__mocks__/server";
import { render, testQueryClient } from "../__test__/unit/test-utils";
import { OidcBoundary } from "./OidcBoundary";

const auth = vi.hoisted(() => ({
  isLoading: false,
  isAuthenticated: true,
  activeNavigator: undefined as string | undefined,
  error: undefined as Error | undefined,
  user: {
    access_token: "access-1",
    expires_at: 1_700_000_000,
    profile: { sub: "alice", name: "Alice Martin" },
    state: {} as { returnTo?: string },
  },
  signoutRedirect: vi.fn((): Promise<void | null> => Promise.resolve()),
  signinRedirect: vi.fn((): Promise<void | null> => Promise.resolve()),
  signinSilent: vi.fn((): Promise<{ access_token: string } | null> => Promise.resolve(null)),
  removeUser: vi.fn(() => Promise.resolve()),
}));

/** The settings OidcBoundary hands to AuthProvider, for the storage assertions. */
const providerSettings = vi.hoisted(
  () => ({ current: undefined }) as { current: Record<string, unknown> | undefined }
);

vi.mock("react-oidc-context", () => ({
  AuthProvider: ({ children, ...settings }: { children: ReactNode } & Record<string, unknown>) => {
    providerSettings.current = settings;
    return children;
  },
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

const signedInCaller = {
  iamEnabled: true,
  username: "alice",
  email: "alice.martin@example.com",
  roles: ["editor"],
  permissions: ["pipeline:read"],
};

describe("signed-in session", () => {
  beforeEach(() => {
    auth.isLoading = false;
    auth.isAuthenticated = true;
    auth.activeNavigator = undefined;
    auth.error = undefined;
    auth.user = {
      access_token: "access-1",
      expires_at: 1_700_000_000,
      profile: { sub: "alice", name: "Alice Martin" },
      state: {},
    };
    auth.signoutRedirect.mockReset();
    auth.signoutRedirect.mockImplementation(() => Promise.resolve());
    auth.signinRedirect.mockReset();
    auth.signinRedirect.mockImplementation(() => Promise.resolve());
    auth.signinSilent.mockReset();
    auth.signinSilent.mockImplementation(() => Promise.resolve(null));
    auth.removeUser.mockReset();
    auth.removeUser.mockImplementation(() => Promise.resolve());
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
    await act(async () => {
      await auth.signoutRedirect.mock.results[0]?.value;
    });
    expect(auth.removeUser).not.toHaveBeenCalled();
  });

  it("removes the local session when sign-out does not redirect", async () => {
    auth.signoutRedirect.mockResolvedValue(null);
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

    await userEvent.click(await screen.findByRole("button", { name: "Sign out" }));
    await waitFor(() => expect(auth.removeUser).toHaveBeenCalledTimes(1));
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
    expect(document.querySelector(".pf-v6-c-background-image")).toBeInTheDocument();
    expect(screen.queryByText("No access assigned")).not.toBeInTheDocument();
    expect(screen.queryByText("pipeline list")).not.toBeInTheDocument();
  });

  it("keeps the application mounted when a later caller lookup fails", async () => {
    let fail = false;
    server.use(
      http.get("*/api/me", () =>
        fail
          ? HttpResponse.json({ message: "unavailable" }, { status: 500 })
          : HttpResponse.json(signedInCaller)
      )
    );

    render(
      <OidcBoundary>
        <p>pipeline list</p>
      </OidcBoundary>
    );

    expect(await screen.findByText("pipeline list")).toBeInTheDocument();

    fail = true;
    await act(async () => {
      await testQueryClient.refetchQueries({ queryKey: ["me"] });
    });

    // The failure reaches the cache before React re-renders, so asserting
    // straight after the refetch passes even when the app does unmount. Wait
    // for the render that failure would have caused, then check it did not.
    await waitFor(() =>
      expect(testQueryClient.getQueryState(["me", "alice"])?.status).toBe("error")
    );

    expect(screen.getByText("pipeline list")).toBeInTheDocument();
    expect(screen.queryByText("Could not load your access")).not.toBeInTheDocument();
  });

  it("replaces the application when a later caller lookup confirms no access", async () => {
    let permissions = ["pipeline:read"];
    server.use(
      http.get("*/api/me", () => HttpResponse.json({ ...signedInCaller, permissions }))
    );

    render(
      <OidcBoundary>
        <p>pipeline list</p>
      </OidcBoundary>
    );

    expect(await screen.findByText("pipeline list")).toBeInTheDocument();

    permissions = [];
    await act(async () => {
      await testQueryClient.refetchQueries({ queryKey: ["me"] });
    });

    expect(await screen.findByText("No access assigned")).toBeInTheDocument();
    expect(screen.queryByText("pipeline list")).not.toBeInTheDocument();
  });

  it("keeps the application mounted during a silent renewal", async () => {
    auth.isLoading = true;
    auth.activeNavigator = "signinSilent";
    server.use(caller(signedInCaller));

    render(
      <OidcBoundary>
        <p>pipeline list</p>
      </OidcBoundary>
    );

    expect(await screen.findByText("pipeline list")).toBeInTheDocument();
  });

  it("blocks the application on the first session check and on an interactive redirect", () => {
    auth.isLoading = true;
    auth.isAuthenticated = false;
    const view = render(
      <OidcBoundary>
        <p>pipeline list</p>
      </OidcBoundary>
    );
    expect(screen.queryByText("pipeline list")).not.toBeInTheDocument();
    expect(screen.getByLabelText("Checking your session…")).toBeInTheDocument();

    auth.isAuthenticated = true;
    auth.activeNavigator = "signinRedirect";
    view.rerender(
      <OidcBoundary>
        <p>pipeline list</p>
      </OidcBoundary>
    );
    expect(screen.queryByText("pipeline list")).not.toBeInTheDocument();

    auth.activeNavigator = "signoutRedirect";
    view.rerender(
      <OidcBoundary>
        <p>pipeline list</p>
      </OidcBoundary>
    );
    expect(screen.queryByText("pipeline list")).not.toBeInTheDocument();
  });

  it("keeps the application mounted when the access token is renewed", async () => {
    let calls = 0;
    server.use(
      http.get("*/api/me", () => {
        calls += 1;
        return HttpResponse.json(signedInCaller);
      })
    );
    const view = render(
      <OidcBoundary>
        <p>pipeline list</p>
      </OidcBoundary>
    );
    expect(await screen.findByText("pipeline list")).toBeInTheDocument();
    const afterLoad = calls;

    auth.user = {
      ...auth.user,
      access_token: "access-2",
      expires_at: auth.user.expires_at + 300,
    };
    view.rerender(
      <OidcBoundary>
        <p>pipeline list</p>
      </OidcBoundary>
    );

    expect(screen.getByText("pipeline list")).toBeInTheDocument();
    await act(async () => {
      await Promise.resolve();
    });
    expect(calls).toBe(afterLoad);
    expect(screen.queryByLabelText("Checking your session…")).not.toBeInTheDocument();
  });

  it("retries the caller request with the token silent renewal returned", async () => {
    auth.signinSilent.mockResolvedValue({ access_token: "renewed" });
    server.use(
      http.get("*/api/me", ({ request }) => {
        if (request.headers.get("Authorization") !== "Bearer renewed") {
          return HttpResponse.json({ message: "expired" }, { status: 401 });
        }
        return HttpResponse.json(signedInCaller);
      })
    );

    render(
      <OidcBoundary>
        <p>pipeline list</p>
      </OidcBoundary>
    );

    expect(await screen.findByText("pipeline list")).toBeInTheDocument();
    expect(auth.signinSilent).toHaveBeenCalledTimes(1);
    expect(auth.signinRedirect).not.toHaveBeenCalled();
  });

  it("starts sign-in when silent renewal does not return a token, and can try again", async () => {
    auth.signinSilent.mockResolvedValue(null);
    auth.signinRedirect.mockResolvedValue(null);
    server.use(caller({ message: "expired" }, 401));

    render(
      <OidcBoundary>
        <p>pipeline list</p>
      </OidcBoundary>
    );

    await waitFor(() => expect(auth.signinRedirect).toHaveBeenCalledTimes(1));
    await act(async () => {
      await auth.signinRedirect.mock.results[0]?.value;
    });
    await userEvent.click(await screen.findByRole("button", { name: "Try again" }));
    await waitFor(() => expect(auth.signinRedirect).toHaveBeenCalledTimes(2));
    expect(screen.queryByText("pipeline list")).not.toBeInTheDocument();
  });

  it("sends the access token when effects are replayed", async () => {
    let authorization: string | null = null;
    server.use(
      http.get("*/api/me", ({ request }) => {
        authorization = request.headers.get("Authorization");
        return HttpResponse.json(signedInCaller);
      })
    );

    render(
      <StrictMode>
        <OidcBoundary>
          <p>pipeline list</p>
        </OidcBoundary>
      </StrictMode>
    );

    expect(await screen.findByText("pipeline list")).toBeInTheDocument();
    expect(authorization).toBe("Bearer access-1");
  });

  // DDD-79: the token must never reach localStorage, sessionStorage or a
  // cookie. Asserted through the stores themselves, because a refactor that
  // drops the prop would otherwise fall back to the sessionStorage default
  // without any test noticing.
  describe("token storage", () => {
    const settings = () => {
      render(
        <OidcBoundary>
          <p>pipeline list</p>
        </OidcBoundary>
      );
      const captured = providerSettings.current;
      if (!captured) throw new Error("AuthProvider was not rendered");
      return captured as {
        userStore: WebStorageStateStore;
        stateStore: WebStorageStateStore;
      };
    };

    it("keeps the user out of web storage", async () => {
      const { userStore } = settings();

      await userStore.set("probe", "token");

      expect(await userStore.get("probe")).toBe("token");
      expect(window.sessionStorage.getItem("oidc.probe")).toBeNull();
      expect(window.localStorage.getItem("oidc.probe")).toBeNull();
    });

    it("keeps the PKCE verifier in sessionStorage so it survives the redirect", async () => {
      const { stateStore } = settings();

      await stateStore.set("probe", "verifier");

      expect(window.sessionStorage.getItem("oidc.probe")).toBe("verifier");
      window.sessionStorage.removeItem("oidc.probe");
    });
  });
});
