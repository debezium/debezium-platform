import type { VaultUsage } from "../apis/types";

/** How many sources, destinations, transforms and connections refer to a vault. */
export const vaultUsageCount = (usedBy: VaultUsage | undefined | null): number =>
  (usedBy?.sources?.length ?? 0) +
  (usedBy?.destinations?.length ?? 0) +
  (usedBy?.transforms?.length ?? 0) +
  (usedBy?.connections?.length ?? 0);

/**
 * Whether anything refers to a vault: a source, destination, transform or connection, or the
 * settings of the platform for the offset store and the schema history. The conductor then
 * refuses to rename or delete it.
 */
export const vaultInUse = (usedBy: VaultUsage | undefined | null): boolean =>
  vaultUsageCount(usedBy) > 0 || usedBy?.platformSettings === true;
