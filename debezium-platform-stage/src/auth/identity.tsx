import { createContext, useContext, type ReactNode } from "react";

export type Caller = {
  iamEnabled: boolean;
  subject?: string;
  username?: string;
  email?: string;
  roles?: string[];
  permissions?: string[];
};

export type Identity = {
  /** False when the UI was not given an issuer. Everything is then permitted. */
  iamEnabled: boolean;
  status: "ready" | "loading" | "error" | "mismatch" | "no-access";
  displayName: string;
  username?: string;
  email?: string;
  roles: string[];
  permissions: string[];
  errorMessage?: string;
  signOut?: () => void;
  retry?: () => void;
};

export const OPEN_ACCESS: Identity = {
  iamEnabled: false,
  status: "ready",
  displayName: "",
  roles: [],
  permissions: ["*"],
};

const IdentityContext = createContext<Identity>(OPEN_ACCESS);

export const IdentityProvider = ({
  value,
  children,
}: {
  value: Identity;
  children: ReactNode;
}) => <IdentityContext.Provider value={value}>{children}</IdentityContext.Provider>;

export const useIdentity = (): Identity => useContext(IdentityContext);
