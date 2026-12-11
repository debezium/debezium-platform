import { useQuery, type UseQueryResult } from "@tanstack/react-query";
import { fetchData } from "../apis/apis";
import { vaultSettingsPath } from "../apis/endpoints";
import type { VaultSettings } from "../apis/types";

export const VAULT_SETTINGS_QUERY_KEY = ["vaultSettings"] as const;

/**
 * Whether this platform resolves pipeline credentials from an external secret store, and
 * the settings every vault shares (store address, role, audience).
 *
 * This is a setting of the deployment, not of the user interface: it is asked once and
 * kept, and it is not polled. The request fails with 403 for a user who may not read
 * vaults; callers tell that apart from "the feature is off" through the error's status.
 *
 * @param enabled false to ask nothing yet (a configuration field asks only once `${` is typed)
 */
export const useVaultSettings = (enabled = true): UseQueryResult<VaultSettings, Error> =>
  useQuery<VaultSettings, Error>({
    queryKey: VAULT_SETTINGS_QUERY_KEY,
    queryFn: () => fetchData<VaultSettings>(vaultSettingsPath()),
    staleTime: Infinity,
    retry: false,
    enabled,
  });
