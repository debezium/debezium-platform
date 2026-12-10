import { useQuery } from "@tanstack/react-query";
import { InMemoryWebStorage, WebStorageStateStore } from "oidc-client-ts";
import { useCallback, useEffect, useLayoutEffect, type ReactNode } from "react";
import { useTranslation } from "react-i18next";
import { AuthProvider, useAuth } from "react-oidc-context";
import { useLocation, useNavigate } from "react-router-dom";
import { request } from "../apis/client";
import { mePath } from "../apis/endpoints";
import { getOidcClientId, getOidcIssuer } from "../config";
import { IdentityProvider, type Caller, type Identity } from "./identity";
import { consumeReturnTo, rememberReturnTo, safeReturnTo } from "./returnTo";
import { NoAccess, SessionLoading, SessionMessage } from "./SessionScreens";
import { clearTokenAccess, registerTokenAccess } from "./tokenAccess";

let loginRedirectStarted = false;

/**
 * react-oidc-context catches a navigator failure, records it on `auth.error`,
 * and resolves `null`. The promise does not reject, so `.catch` never runs.
 * A redirect that succeeds resolves `undefined` because the page is leaving.
 */
const navigatorFailed = (result: unknown): boolean => result === null;

const currentReturnTo = (): string => {
  const path = `${window.location.pathname}${window.location.search}`;
  return safeReturnTo(path) ?? "/";
};

/**
 * Access and refresh tokens stay in memory for the life of this page.
 * A reload drops them and the app signs in again. Created
 * once at module scope so an AuthProvider remount — StrictMode does one on
 * every mount in development — does not throw the session away.
 */
const userStore = new WebStorageStateStore({ store: new InMemoryWebStorage() });

/**
 * The PKCE `code_verifier` and the OAuth `state`
 * Set explicitly: the library default is localStorage, which would keep both past 
 * a browser restart and share them with every other tab on this origin.
 */
const stateStore = new WebStorageStateStore({ store: window.sessionStorage });

/** Authorization Code + PKCE. Tokens are never written to web storage. */
export const OidcBoundary = ({ children }: { children: ReactNode }) => {
  const issuer = getOidcIssuer();
  const clientId = getOidcClientId();

  if (!issuer) return <>{children}</>;
  if (!clientId) return <MissingClient />;

  const origin = window.location.origin;
  return (
    <AuthProvider
      authority={issuer}
      client_id={clientId}
      redirect_uri={`${origin}/callback`}
      post_logout_redirect_uri={origin}
      response_type="code"
      scope="openid profile email"
      userStore={userStore}
      stateStore={stateStore}
      automaticSilentRenew
      // The name claim is on the ID token. Skipping userinfo avoids a second
      // cross-origin call that the issuer may not allow from the browser.
      loadUserInfo={false}
      onSigninCallback={() => {
        window.history.replaceState({}, document.title, window.location.pathname);
      }}
    >
      <AuthenticatedSession>{children}</AuthenticatedSession>
    </AuthProvider>
  );
};

const MissingClient = () => {
  const { t } = useTranslation();
  return <SessionMessage title={t("auth.configTitle")} body={t("auth.configBody")} />;
};

const AuthenticatedSession = ({ children }: { children: ReactNode }) => {
  const auth = useAuth();
  const { t } = useTranslation();
  const location = useLocation();
  const navigate = useNavigate();

  const signOut = useCallback(() => {
    void auth.signoutRedirect().then((result) => {
      if (navigatorFailed(result)) {
        void auth.removeUser();
      }
    });
  }, [auth]);

  const beginLogin = useCallback(() => {
    if (loginRedirectStarted) return;
    loginRedirectStarted = true;
    const returnTo = currentReturnTo();
    rememberReturnTo(returnTo);
    void auth.signinRedirect({ state: { returnTo } }).then((result) => {
      if (navigatorFailed(result)) {
        loginRedirectStarted = false;
      }
    });
  }, [auth]);

  // Layout, so the token is registered before CallerGate's query effect
  // fetches. Re-runs when the session changes and must not clear on the way
  // out: that would drop a renewal already in flight.
  useLayoutEffect(() => {
    registerTokenAccess({
      getAccessToken: () => auth.user?.access_token,
      refreshAccessToken: async () => {
        const user = await auth.signinSilent();
        if (!user?.access_token) {
          beginLogin();
          return undefined;
        }
        return user.access_token;
      },
    });
  }, [auth, beginLogin]);

  // Paired with the registration above. Its own effect so a session update
  // does not clear the bridge, including under StrictMode's setup/cleanup/setup.
  useLayoutEffect(() => () => clearTokenAccess(), []);

  useEffect(() => {
    if (auth.isAuthenticated) {
      loginRedirectStarted = false;
    }
  }, [auth.isAuthenticated]);

  useEffect(() => {
    if (auth.isLoading || auth.activeNavigator) return;

    if (auth.isAuthenticated) {
      if (location.pathname === "/callback") {
        const target = safeReturnTo(auth.user?.state) ?? consumeReturnTo();
        navigate(target, { replace: true });
      }
      return;
    }

    if (auth.error) return;
    beginLogin();
  }, [
    auth.isLoading,
    auth.isAuthenticated,
    auth.activeNavigator,
    auth.error,
    auth.user?.state,
    location.pathname,
    navigate,
    beginLogin,
  ]);

  // signinSilent sets isLoading. An already signed-in refresh must not unmount
  // the page. The first load and the interactive redirects still block.
  const silentRenewal = auth.isAuthenticated && auth.activeNavigator === "signinSilent";
  if (
    !silentRenewal &&
    (auth.isLoading ||
      auth.activeNavigator === "signinRedirect" ||
      auth.activeNavigator === "signoutRedirect")
  ) {
    return <SessionLoading />;
  }

  if (!auth.isAuthenticated) {
    if (auth.error) {
      return (
        <SessionMessage
          title={t("auth.sessionErrorTitle")}
          body={auth.error.message || t("auth.sessionErrorBody")}
          onRetry={() => {
            loginRedirectStarted = false;
            beginLogin();
          }}
        />
      );
    }
    return <SessionLoading />;
  }

  return <CallerGate signOut={signOut}>{children}</CallerGate>;
};

const displayNameFor = (caller: Caller, tokenName: unknown): string => {
  if (typeof tokenName === "string" && tokenName.trim()) return tokenName;
  return caller.username || caller.email || "";
};

const CallerGate = ({
  children,
  signOut,
}: {
  children: ReactNode;
  signOut: () => void;
}) => {
  const auth = useAuth();
  const { t } = useTranslation();
  const query = useQuery({
    // Subject, not token expiry. Silent renew replaces expires_at, and a key
    // that includes it remounts the whole app on every refresh.
    queryKey: ["me", auth.user?.profile.sub ?? ""],
    queryFn: () => request<Caller>(mePath()),
    retry: false,
  });

  if (query.isPending) return <SessionLoading />;

  if (query.isLoadingError) {
    return (
      <SessionMessage
        title={t("auth.identityErrorTitle")}
        body={t("auth.identityErrorBody")}
        onRetry={() => {
          void query.refetch();
        }}
        onSignOut={signOut}
      />
    );
  }

  const caller = query.data;
  const permissions = caller.permissions ?? [];
  const identity: Identity = {
    iamEnabled: caller.iamEnabled,
    status: !caller.iamEnabled ? "mismatch" : permissions.length === 0 ? "no-access" : "ready",
    displayName: displayNameFor(caller, auth.user?.profile.name),
    username: caller.username,
    email: caller.email,
    roles: caller.roles ?? [],
    permissions,
    signOut,
    retry: () => {
      void query.refetch();
    },
  };

  if (identity.status === "mismatch") {
    return (
      <IdentityProvider value={identity}>
        <SessionMessage
          title={t("auth.mismatchTitle")}
          body={t("auth.mismatchBody")}
          onSignOut={signOut}
        />
      </IdentityProvider>
    );
  }

  if (identity.status === "no-access") {
    return (
      <IdentityProvider value={identity}>
        <NoAccess />
      </IdentityProvider>
    );
  }

  return <IdentityProvider value={identity}>{children}</IdentityProvider>;
};
