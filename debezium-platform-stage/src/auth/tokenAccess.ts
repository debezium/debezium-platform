/**
 * The fetch layer cannot call React hooks. The signed-in session registers
 * itself here, and every conductor call reads the current access token.
 */

export type TokenAccess = {
  getAccessToken: () => string | undefined;
  /**
   * Renew the session. Return the new access token, or undefined when renewal
   * failed. Implementations that fail permanently should send the user to the
   * identity provider themselves.
   */
  refreshAccessToken: () => Promise<string | undefined>;
};

const unavailable: TokenAccess = {
  getAccessToken: () => undefined,
  refreshAccessToken: async () => undefined,
};

let current: TokenAccess = unavailable;
let inflight: Promise<string | undefined> | null = null;

export const getAccessToken = (): string | undefined => current.getAccessToken();

/** One renewal shared by every 401 that arrives together. */
export const refreshAccessToken = (): Promise<string | undefined> => {
  if (!inflight) {
    inflight = current.refreshAccessToken().finally(() => {
      inflight = null;
    });
  }
  return inflight;
};

export const registerTokenAccess = (access: TokenAccess): void => {
  current = access;
};

export const clearTokenAccess = (): void => {
  current = unavailable;
  inflight = null;
};
