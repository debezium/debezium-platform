import { useQuery } from "@tanstack/react-query";
import { useCallback, useEffect, type ReactNode } from "react";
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

const currentReturnTo = (): string => {
  const path = `${window.location.pathname}${window.location.search}`;
  return safeReturnTo(path) ?? "/";
};

/**
 * Authorization Code + PKCE. The user store is oidc-client-ts's default,
 * sessionStorage, so a reload of this tab keeps the session.
 */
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
    void auth.signoutRedirect().catch(() => {
      void auth.removeUser();
    });
  }, [auth]);

  const beginLogin = useCallback(() => {
    if (loginRedirectStarted) return;
    loginRedirectStarted = true;
    const returnTo = currentReturnTo();
    rememberReturnTo(returnTo);
    void auth.signinRedirect({ state: { returnTo } }).catch(() => {
      loginRedirectStarted = false;
    });
  }, [auth]);

  registerTokenAccess({
    getAccessToken: () => auth.user?.access_token,
    refreshAccessToken: async () => {
      try {
        const user = await auth.signinSilent();
        return user?.access_token;
      } catch {
        beginLogin();
        return undefined;
      }
    },
  });

  useEffect(() => () => clearTokenAccess(), []);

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

  if (auth.isLoading || auth.activeNavigator === "signinRedirect" || auth.activeNavigator === "signoutRedirect") {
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
    queryKey: ["me", auth.user?.expires_at ?? 0],
    queryFn: () => request<Caller>(mePath()),
    retry: false,
  });

  if (query.isPending) return <SessionLoading />;

  if (query.isError) {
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
