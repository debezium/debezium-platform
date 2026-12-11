import { useMemo } from "react";
import { useQuery } from "@tanstack/react-query";
import { fetchData } from "../apis/apis";
import { vaultsPath } from "../apis/endpoints";
import type { VaultEntry } from "../apis/types";
import { vaultReference, type VaultReferenceOption } from "../utils/vaultReference";
import { useVaultSettings } from "./useVaultSettings";

/**
 * Every reference the vault catalog offers, for the completion in configuration fields.
 *
 * Nothing is asked until `wanted` is true: a form that never sees `${` sends no request and
 * behaves as it did before vaults. The list is empty when vaults are off, when the user may
 * not read them, and when the conductor does not answer: the field is then plain text, and a
 * reference can still be typed or pasted.
 */
export const useVaultReferences = (wanted: boolean): VaultReferenceOption[] => {
  const { data: settings } = useVaultSettings(wanted);

  const { data: vaults } = useQuery<VaultEntry[], Error>({
    // The key of the vault list: a saved or deleted vault refreshes both (see mutations.ts).
    queryKey: ["vaults"],
    queryFn: () => fetchData<VaultEntry[]>(vaultsPath()),
    enabled: wanted && settings?.enabled === true,
    retry: false,
  });

  return useMemo(
    () =>
      (Array.isArray(vaults) ? vaults : []).flatMap((vault) =>
        (vault.items ?? []).map((key) => ({
          vault: vault.name,
          key,
          reference: vaultReference(vault.name, key),
        }))
      ),
    [vaults]
  );
};
