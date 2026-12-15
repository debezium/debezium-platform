import type { SnapshotState, SnapshotType } from "./snapshots";

export type { SnapshotState, SnapshotType };

export interface CatalogComponentEntry {
  class: string;
  name: string;
  description: string;
  descriptor: string;
}

export type Catalog = CatalogComponentEntry & { role: string };

export interface SchemaPropertyValidation {
  type: string;
  values?: string[];
}

export interface SchemaPropertyValueDependant {
  values: string[];
  dependants: string[];
}

export interface SchemaPropertyDisplay {
  label: string;
  description: string;
  group: string;
  groupOrder: number;
  width?: "short" | "medium" | "long";
  importance?: "high" | "medium" | "low";
}

export interface SchemaProperty {
  name: string;
  type: "string" | "number" | "boolean" | "list";
  required?: boolean;
  default?: string;
  display: SchemaPropertyDisplay;
  validation: SchemaPropertyValidation[];
  valueDependants: SchemaPropertyValueDependant[];
}

export interface SchemaGroup {
  name: string;
  order: number;
  description: string;
}

export interface ConnectorSchema {
  name: string;
  type: string;
  version: string;
  metadata: { description: string };
  properties: SchemaProperty[];
  groups: SchemaGroup[];
}

export type Properties = { key: string; value: string };

export type SelectedDataListItem = {
  schemas: string[];
  tables: string[];
  values?: Record<string, string[]>;
};

export interface CatalogApiResponse {
  schemaVersion: string;
  build: {
    version: string;
    timestamp: string;
    sourceRepository: string;
    sourceCommit: string;
    sourceBranch: string;
  };
  components: {
    converter: CatalogComponentEntry[];
    "custom-converter": CatalogComponentEntry[];
    predicate: CatalogComponentEntry[];
    "server-sink": CatalogComponentEntry[];
    "sink-connector": CatalogComponentEntry[];
    "source-connector": CatalogComponentEntry[];
    transformation: CatalogComponentEntry[];
  };
}

// Monitoring API Types
export interface PanelVisualization {
  type: "area" | "line" | "donut-utilization";
  suggestedStep: string;
}

export interface PanelResponse {
  id: string;
  title: string;
  description: string;
  category: "streaming" | "snapshot";
  unit: string;
  visualization: PanelVisualization;
}

export interface PanelsListResponse {
  panels: PanelResponse[];
}

export interface TimeRange {
  start: string;
  end: string;
  step: string;
}

export interface TimeSeries {
  labels: Record<string, string>;
  datapoints: [number, number][]; // [timestamp, value]
}

export interface PanelMetadata {
  queryDurationMs: number;
}

export interface PanelQueryResponse {
  panelId: string;
  pipelineId: string;
  timeRange: TimeRange;
  series: TimeSeries[];
  metadata: PanelMetadata;
}

export type Vault = {
  name: string;
  id: number;
};

/** A source, destination, transform or connection whose configuration refers to a vault. */
export type VaultUser = {
  id: number;
  name: string;
};

/**
 * What uses a vault. Derived by the conductor from the references; read-only.
 * `platformSettings` is true when the platform's own settings for the offset store or the
 * schema history refer to the vault: nothing is bound to it then, and every pipeline uses it.
 */
export type VaultUsage = {
  sources: VaultUser[];
  destinations: VaultUser[];
  transforms: VaultUser[];
  connections?: VaultUser[];
  platformSettings?: boolean;
};

/**
 * A vault as the catalog holds it: where the credentials are in the secret store and the
 * names of their keys. The platform never holds a value, so none is ever in here.
 */
export type VaultEntry = {
  id: number;
  name: string;
  description?: string | null;
  path: string;
  designTimePath?: string | null;
  items: string[];
  usedBy: VaultUsage;
};

/** What is sent to create or change a vault. `usedBy` is the conductor's, never sent. */
export type VaultPayload = {
  name: string;
  description?: string;
  path: string;
  designTimePath?: string;
  items: string[];
};

/** The settings every vault shares, from `GET /api/vaults/settings`. Nothing here is a secret. */
export type VaultSettings = {
  enabled: boolean;
  address?: string | null;
  authRole?: string | null;
  /** Where the store mounts the Kubernetes authentication of this cluster. */
  authMount?: string | null;
  audience: string;
  /**
   * Whether the conductor itself reads the secret store, to check a connection that holds
   * references, and the role it logs in with. Absent on a conductor that cannot.
   */
  designTime?: { enabled: boolean; authRole?: string | null } | null;
};

export type Transform = {
  name: string;
  id: number;
};

export type PipelineDestination = {
  name: string;
  id: number;
};

export type PipelineSource = {
  name: string;
  id: number;
};

export type DestinationConfig = {
  [key: string]: string; // Dynamic keys with string values
};

export type ConnectionUnknownConfig = {
  [key: string]: string | number | boolean;
};

export type ConnectionAdditionalConfig = {
  [key: string]: string | number | boolean;
};

export type ConnectionConfig = {
  id: number;
  name: string;
}

/**
 * What is sent to save a source or a destination. It carries no `vaults`: the conductor
 * works out the vaults a resource is bound to from the references in its configuration.
 */
export type Payload = {
  type: string;
  schema: string;
  config: DestinationConfig;
  connection?: ConnectionConfig | Record<string, never>;
  description?: string;
  name: string;
};

export type TableCollection = {
  name: string;
  fullyQualifiedName: string;
};

export type TableSchema = {
  /** Null when the source has no schema level (MySQL, MariaDB, MongoDB). */
  name: string | null;
  collections: TableCollection[];
  collectionCount: number;
};

export type TableCatalog = {
  name: string | null;
  schemas: TableSchema[];
  totalCollections: number;
};

export type TableData = {
  catalogs: TableCatalog[];
};

export type ResourceType = "source" | "destination" | "transform" | "connection" | "pipeline";

export type ConnectionValidationResult = {
  valid: boolean;
  message: string;
  errorType: string;
};

export type ConnectionPayload = {
  type: string;
  id?: string;
  config: ConnectionUnknownConfig | ConnectionAdditionalConfig;
  description?: string;
  name: string;
};

export type PipelineSignalPayload = {
  id: string;
  type: string;
  data?: string;
  additionalData?: {
    additionalProp1: string;
  }
}

export type Destination = {
  type: string;
  schema: string;
  vaults: Vault[];
  config: DestinationConfig;
  connection?: ConnectionConfig;
  description?: string;
  name: string;
  id: number;
};

export type ConnectionsSchema = {
  type: string;
  schema: ConnectionSchema;
}

export type ConnectionSchema = {
  type: string;
  title: string;
  description: string;
  required: string[];
  additionalProperties: {
    type: string;
  };
  properties: Record<string, {
    type: string;
    title: string;
  }>;
};

export type Connection = {
  type: string;
  config: ConnectionUnknownConfig;
  description?: string;
  name: string;
  id: number;
};

export type PipelineStatus = "FAILED" | "DEPLOYING" | "RUNNING";

export type Pipeline = {
  name: string;
  id: number;
  errorMessage: string
  source: PipelineSource;
  destination: PipelineDestination;
  status: PipelineStatus;
  description?: string;
  transforms: Transform[];
  logLevel: string;
  logLevels: Record<string, string>;
  activeSnapshotType?: SnapshotType | null;
  activeSnapshotStatus?: SnapshotState | null;
};

export type PipelinePayload = {
  name: string;
  source: PipelineSource;
  destination: PipelineDestination;
  description?: string;
  transforms: Transform[];
  logLevel: string;
  logLevels: Record<string, string>;
};

export type PipelineUpdatePayload = {
  name: string;
  description?: string;
  transforms: Transform[];
  logLevel: string;
  logLevels: Record<string, string>;
};

export type DestinationApiResponse = Destination[];

export type SourceConfig = {
  [key: string]: string; // Dynamic keys with string values
};

export type Source = {
  type: string;
  schema: string;
  vaults: Vault[];
  config: SourceConfig;
  connection?: ConnectionConfig;
  description?: string;
  name: string;
  id: number;
};

export type Predicate = {
  type: string;
  config: Record<string, string>;
  negate?: boolean;
}

export type TransformData = {
  type: string;
  schema: string;
  vaults: Vault[];
  config: SourceConfig;
  description?: string;
  predicate?: Predicate;
  name: string;
  id: number;
};

/** What is sent to save a transform. No `vaults`: see {@link Payload}. */
export type TransformPayload = {
  type: string;
  schema: string;
  config: SourceConfig;
  description?: string;
  predicate?: Predicate;
  name: string;
};

export type TransformApiResponse = TransformData[];

export type SourceApiResponse = Source[];

export type ConnectionsApiResponse = Connection[];

export type PipelineApiResponse = Pipeline[];

export type SignalDataCollectionVerifyResponse = {
  exists: boolean;
  message: string;
};
