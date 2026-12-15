export type FeatureFlagMode = "hidden" | "comingSoon";

export type FeatureFlagConfig = {
  enabled: boolean;
  mode: FeatureFlagMode;
};

export const featureConfig = {
  // The pages exist. Whether the platform resolves credentials from a secret store is a
  // setting of the deployment, read at run time from the conductor (useVaultSettings).
  Vault: { enabled: true, mode: "hidden" },
  Connection: { enabled: true, mode: "hidden" },
  Transforms: { enabled: true, mode: "hidden" },
  Alerts: { enabled: true, mode: "hidden" },
  PipelineMonitoring: { enabled: true, mode: "hidden" },
  PipelineAction: { enabled: true, mode: "hidden" },
  PipelineLogs: { enabled: true, mode: "hidden" },
  PipelineSnapshots: { enabled: true, mode: "hidden" },
} as const satisfies Record<string, FeatureFlagConfig>;

export type FeatureFlag = keyof typeof featureConfig;

/**
 * UI policy for disabled features.
 * - `false`: coming-soon features stay in the sidebar and remain reachable, with the coming-soon overlay.
 * - `true`: disabled features are omitted from the sidebar and their routes 404.
 */
export const featureFlagUi = {
  hideDisabledFeaturesFromNav: true,
};

export const featureFlags = Object.keys(featureConfig) as FeatureFlag[];

export const PIPELINE_TAB_FEATURE_FLAGS = {
  snapshots: "PipelineSnapshots",
  action: "PipelineAction",
  logs: "PipelineLogs",
  monitoring: "PipelineMonitoring",
} as const;

export type GatedPipelineTab = keyof typeof PIPELINE_TAB_FEATURE_FLAGS;

const PIPELINE_TAB_ORDER = [
  "overview",
  "snapshots",
  "action",
  "monitoring",
  "logs",
  "edit",
] as const;

export const isFeatureEnabled = (flag: FeatureFlag): boolean =>
  featureConfig[flag].enabled;

export const isFeatureHidden = (flag: FeatureFlag): boolean => {
  const config = featureConfig[flag] as FeatureFlagConfig;
  return !config.enabled && config.mode === "hidden";
};

export const isFeatureComingSoon = (flag: FeatureFlag): boolean => {
  const config = featureConfig[flag] as FeatureFlagConfig;
  return !config.enabled && config.mode === "comingSoon";
};

/** Hidden features are never routable; coming-soon features are always routable so the
 *  overlay can be shown — `hideDisabledFeaturesFromNav` only 404s truly hidden features. */
export const isFeatureAccessible = (flag: FeatureFlag | undefined): boolean => {
  if (!flag) {
    return true;
  }
  if (isFeatureHidden(flag)) {
    return false;
  }
  if (isFeatureComingSoon(flag)) {
    return true;
  }
  if (featureFlagUi.hideDisabledFeaturesFromNav) {
    return isFeatureEnabled(flag);
  }
  return true;
};

/** Hidden features are always excluded from nav; coming-soon features stay unless stripped.
 *  `hideDisabledFeaturesFromNav` only strips features whose mode is "hidden" — features
 *  with mode "comingSoon" are always shown in the nav so the coming-soon overlay is visible.
 */
export const isRouteNavVisible = (flag: FeatureFlag | undefined): boolean => {
  if (!flag) {
    return true;
  }
  if (isFeatureHidden(flag)) {
    return false;
  }
  if (isFeatureComingSoon(flag)) {
    return true;
  }
  if (featureFlagUi.hideDisabledFeaturesFromNav) {
    return isFeatureEnabled(flag);
  }
  return true;
};

export const getEnabledPipelineTabs = (): string[] =>
  PIPELINE_TAB_ORDER.filter((tab) => {
    const flag =
      PIPELINE_TAB_FEATURE_FLAGS[tab as GatedPipelineTab];
    return flag === undefined || isFeatureEnabled(flag);
  });

export const isPipelineTabEnabled = (tab: string): boolean =>
  getEnabledPipelineTabs().includes(tab);

export const getPipelineDetailsRoutePattern = (): RegExp => {
  const enabledTabs = getEnabledPipelineTabs().join("|");
  return new RegExp(`^\\/pipeline\\/[^/]+\\/(${enabledTabs})$`);
};

export type FeaturePageAccess = "enabled" | "comingSoon" | "unavailable";

/** How a feature should appear in the UI given the current flag config and nav policy. */
export const getFeaturePageAccess = (flag: FeatureFlag): FeaturePageAccess => {
  if (isFeatureEnabled(flag)) {
    return "enabled";
  }
  if (isFeatureAccessible(flag) && isFeatureComingSoon(flag)) {
    return "comingSoon";
  }
  return "unavailable";
};

export const getComingSoonFlags = (): FeatureFlag[] =>
  featureFlags.filter(isFeatureComingSoon);
