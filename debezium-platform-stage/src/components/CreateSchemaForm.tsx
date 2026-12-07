import React, { useCallback, useEffect, useLayoutEffect, useMemo, useRef, useState } from "react";
import {
  Button,
  Card,
  CardBody,
  Content,
  Form,
  FormFieldGroup,
  FormFieldGroupHeader,
  FormGroup,
  FormHelperText,
  HelperText,
  HelperTextItem,
  InputGroup,
  InputGroupItem,
  JumpLinks,
  JumpLinksItem,
  MenuToggle,
  MenuToggleElement,
  Modal,
  ModalBody,
  ModalFooter,
  ModalHeader,
  ModalVariant,
  Select,
  SelectList,
  SelectOption,
  SelectOptionProps,
  Skeleton,
  Split,
  SplitItem,
  Tab,
  Tabs,
  TabTitleText,
  TextInput,
  TextInputGroup,
  TextInputGroupMain,
  TextInputGroupUtilities,
  ToggleGroup,
  ToggleGroupItem,
  Alert,
  ClipboardCopy,
  Tooltip,
  Spinner,
} from "@patternfly/react-core";
import {
  CheckCircleIcon,
  ExclamationCircleIcon,
  ListIcon,
  PlusIcon,
  ThLargeIcon,
  TimesIcon,
} from "@patternfly/react-icons";
import type { TFunction } from "i18next";
import { useTranslation } from "react-i18next";
import { useQuery } from "@tanstack/react-query";
import { useResourceQuery } from "../hooks/useResourceQuery";
import {
  Connection,
  ConnectionConfig,
  Destination,
  fetchData,
  requestErrorMessage,
  Source,
  TableData,
  SignalDataCollectionVerifyResponse,
  verifySignals,
} from "src/apis";

import {
  buildSignalCollectionSetupQuery,
  getConnectionRole,
  getConnectorTypeName,
  getDatabaseType,
} from "@utils/helpers";
import { copyToClipboard } from "@utils/clipboard";
import { useNotification } from "@appContext/index";
import { Catalog, CatalogApiResponse, ConnectorSchema, SchemaGroup, SchemaProperty, SelectedDataListItem } from "../apis/types";
import ConnectorImage from "./ComponentImage";
import TableViewComponent from "./TableViewComponent";
import TableExplorerNotice from "./TableExplorerNotice";
import SchemaGroupSection from "./SchemaGroupSection";
import CreateConnectionModal from "../pages/components/CreateConnectionModal";
import {
  applyExplorerSelection,
  candidateExplorerManagedProperties,
  resolveExplorerBinding,
  selectionFromSchemaValues,
} from "@utils/Datatype";
import {
  buildDependencyMap,
  buildEffectiveSchemaValues,
  collectAllDependants,
} from "@utils/connectorSchemaLayout";
import { buildSchemaConfigPayload } from "@utils/schemaConfigPayload";
import { buildSourceConnectorDisplayGroupedProperties } from "@utils/sourceConnectorDisplayGroups";
import { splitSourceConfigForHydration } from "@utils/sourceConfigSplit";
import {
  AdditionalPropertyRow,
  additionalRowWithNewValueKind,
  createEmptyAdditionalPropertyRow,
  validateAdditionalPropertyRows,
  AdditionalPropertyValueKind,
  AdditionalPropertyRowErrorCode,
} from "@utils/additionalConfigProperties";
import "./CreateSchemaForm.css";
import { AdditionalPropertiesRows } from "./AdditionalPropertiesRows";
import { catalogPath, sourceSignalsVerifyPath, connectionsPath, connectionCollectionsPath } from "../apis/endpoints";
import { PermissionButton } from "../auth/PermissionButton";

interface connectionsList extends Connection {
  role: string;
}

interface CreateSchemaFormProps {
  connectorSchema: ConnectorSchema;
  sourceId?: string;
  destinationId?: string;
  dataType?: string;
  onSubmit: (payload: Record<string, unknown>) => void;
  initialSource?: Source | Destination;
  readOnly?: boolean;
  /** Initial layout; user can still switch via the toggle. Pipeline designer modal uses "tabs". */
  defaultLayoutMode?: "jumplinks" | "tabs";
  hideSignalCollections?: boolean;
  existingNames?: string[];
}

export interface CreateSchemaFormHandle {
  validate: () => boolean;
  submit: () => void;
  /** Populated after the most recent failed `validate()` */
  getLastValidationFailureBody: () => string;
}

const getInitialSelectOptions = (
  connections: connectionsList[],
  connectorId: string
): SelectOptionProps[] => {
  const connectorLower = connectorId.toLowerCase();
  return connections
    .filter((c) => {
      const tl = c.type.toLowerCase();
      return tl === connectorLower || connectorLower.includes(tl) || tl.includes(connectorLower);
    })
    .map((c) => ({
      value: c.id,
      children: c.name,
      icon: <ConnectorImage connectorType={c.type.toLowerCase()} size={25} />,
    }));
};

/** Visual order for jumplinks layout: essentials → schema groups → additional properties. */
function getFirstJumplinkValidationErrorElementId(
  newErrors: Record<string, string | undefined>,
  additionalErrorRowIds: Set<string>,
  orderedGroups: SchemaGroup[],
  groupedProperties: Map<string, SchemaProperty[]>
): string | null {
  if (newErrors["connector-name"]) return "connector-name";
  if (newErrors.connection) return "conn-typeahead-select";

  for (const group of orderedGroups) {
    const props = groupedProperties.get(group.name);
    if (!props?.length) continue;
    const sorted = [...props].sort((a, b) => a.display.groupOrder - b.display.groupOrder);
    for (const prop of sorted) {
      if (newErrors[prop.name]) return `schema-field-${prop.name}`;
    }
  }

  if (additionalErrorRowIds.size > 0) {
    return `addprop-key-input-${Array.from(additionalErrorRowIds)[0]}`;
  }
  return null;
}

function scrollJumplinkValidationTargetIntoView(elementId: string) {
  const el = document.getElementById(elementId);
  if (!el) return;
  el.scrollIntoView({ behavior: "smooth", block: "center" });
  if (el instanceof HTMLElement && typeof el.focus === "function") {
    try {
      el.focus({ preventScroll: true });
    } catch {
      /* non-focusable or focus not allowed */
    }
  }
}

function collectValidationErrorSectionLabels(
  newErrors: Record<string, string | undefined>,
  additionalErrorRowIds: Set<string>,
  orderedGroups: SchemaGroup[],
  groupedProperties: Map<string, SchemaProperty[]>,
  t: TFunction
): string[] {
  const names: string[] = [];
  const seen = new Set<string>();

  const push = (label: string) => {
    if (!seen.has(label)) {
      seen.add(label);
      names.push(label);
    }
  };

  if (newErrors["connector-name"] || newErrors.connection) {
    push(t("connector.jumplinks.connectorEssentials"));
  }

  for (const group of orderedGroups) {
    const props = groupedProperties.get(group.name);
    if (!props?.length) continue;
    if (props.some((p) => !!newErrors[p.name])) {
      push(group.name);
    }
  }

  if (additionalErrorRowIds.size > 0) {
    push(t("connector.jumplinks.additionalProperties"));
  }

  return names;
}

function formatValidationFailureNotificationBody(sections: string[], t: TFunction): string {
  if (sections.length === 0) {
    return t("connector.form.validationFailedGeneric");
  }
  if (sections.length === 1) {
    return t("connector.form.validationFailedInOneSection", { section: sections[0] });
  }
  return t("connector.form.validationFailedInMultipleSections", { list: sections.join(", ") });
}

const CreateSchemaForm = React.forwardRef<
  CreateSchemaFormHandle,
  CreateSchemaFormProps
>(({ connectorSchema, sourceId, destinationId, dataType, onSubmit, initialSource, readOnly = false, defaultLayoutMode = "jumplinks", hideSignalCollections = false, existingNames }, ref) => {
  const { t } = useTranslation();
  const { addNotification } = useNotification();
  const hydratedSourceIdRef = useRef<number | null>(null);
  const initialSchemaValuesRef = useRef<Record<string, string>>({});
  const lastValidationFailureBodyRef = useRef<string>("");

  // Use either sourceId or destinationId
  const connectorId = sourceId || destinationId || "";
  // Determine if this is a destination or source context
  const isDestination = !!destinationId;
  const connectorTypeLabel = isDestination ? "Destination" : "Source";

  // Layout toggle
  const [layoutMode, setLayoutMode] = useState<"jumplinks" | "tabs">(defaultLayoutMode);

  const [connectorName, setConnectorName] = useState("");
  const [description, setDescription] = useState("");

  const [schemaValues, setSchemaValues] = useState<Record<string, string>>({});

  // Additional properties
  const [additionalProps, setAdditionalProps] = useState<Map<string, AdditionalPropertyRow>>(
    new Map()
  );
  const [additionalKeyCount, setAdditionalKeyCount] = useState(0);
  const [additionalErrorRowIds, setAdditionalErrorRowIds] = useState<Set<string>>(new Set());
  const [additionalRowErrorCodes, setAdditionalRowErrorCodes] = useState<Map<string, AdditionalPropertyRowErrorCode[]>>(new Map());

  // Connection
  const [selectedConnection, setSelectedConnection] = useState<ConnectionConfig | undefined>();
  const [connections, setConnections] = useState<connectionsList[]>([]);
  const [isConnectionOpen, setIsConnectionOpen] = useState(false);
  const [connectionInputValue, setConnectionInputValue] = useState("");
  const [connectionFilterValue, setConnectionFilterValue] = useState("");
  const [focusedItemIndex, setFocusedItemIndex] = useState<number | null>(null);
  const [activeItemId, setActiveItemId] = useState<string | null>(null);
  const connectionInputRef = useRef<HTMLInputElement>(null);
  const [isConnectionModalOpen, setIsConnectionModalOpen] = useState(false);

  // Signal
  const [signalCollectionName, setSignalCollectionName] = useState("");
  const [isSignalModalOpen, setIsSignalModalOpen] = useState(false);
  const [signalCollectionNameVerify, setSignalCollectionNameVerify] = useState("");
  const [signalCollectionNameError, setSignalCollectionNameError] = useState<string>();
  const [signalVerified, setSignalVerified] = useState(false);
  const [signalMissingConnection, setSignalMissingConnection] = useState(false);
  const [isSignalLoading, setIsSignalLoading] = useState(false);
  const [signalCopyTooltip, setSignalCopyTooltip] = useState(t("copy"));
  const signalCopyTooltipResetTimeoutRef = useRef<ReturnType<typeof setTimeout> | null>(null);

  useEffect(() => {
    return () => {
      if (signalCopyTooltipResetTimeoutRef.current) {
        clearTimeout(signalCopyTooltipResetTimeoutRef.current);
      }
    };
  }, []);

  const [errors, setErrors] = useState<Record<string, string | undefined>>({});

  const [activeTabKey, setActiveTabKey] = useState(0);

  const [activeSection, setActiveSection] = useState("connector-essentials");
  const activeSectionRef = useRef(activeSection);

  useEffect(() => {
    activeSectionRef.current = activeSection;
  }, [activeSection]);

  const orderedGroups = useMemo(
    () => [...connectorSchema.groups].sort((a, b) => a.order - b.order),
    [connectorSchema.groups]
  );

  const groupedProperties = useMemo(
    () => buildSourceConnectorDisplayGroupedProperties(connectorSchema),
    [connectorSchema]
  );

  const dependencyMap = useMemo(
    () => buildDependencyMap(connectorSchema.properties),
    [connectorSchema.properties]
  );

  const allDependants = useMemo(
    () => collectAllDependants(connectorSchema.properties),
    [connectorSchema.properties]
  );

  const effectiveSchemaValues = useMemo(
    () => buildEffectiveSchemaValues(connectorSchema.properties, schemaValues),
    [connectorSchema.properties, schemaValues]
  );

  const schemaPropertyNames = useMemo(
    () => connectorSchema.properties.map((p) => p.name),
    [connectorSchema.properties]
  );

  const connectorTypeString = dataType || connectorId;

  const signalCollectionSetupQuery = useMemo(
    () => buildSignalCollectionSetupQuery(connectorTypeString, signalCollectionNameVerify),
    [connectorTypeString, signalCollectionNameVerify]
  );

  const handleSignalQueryCopy = async (
    _event: React.ClipboardEvent<HTMLDivElement>,
    text?: React.ReactNode
  ) => {
    const query = text?.toString() ?? signalCollectionSetupQuery;
    const copied = await copyToClipboard(query);

    setSignalCopyTooltip(copied ? t("copied") : t("copyFailed"));
    if (signalCopyTooltipResetTimeoutRef.current) {
      clearTimeout(signalCopyTooltipResetTimeoutRef.current);
    }
    signalCopyTooltipResetTimeoutRef.current = setTimeout(
      () => setSignalCopyTooltip(t("copy")),
      2000
    );
  };

  useLayoutEffect(() => {
    if (!initialSource || !connectorSchema) {
      hydratedSourceIdRef.current = null;
      initialSchemaValuesRef.current = {};
      return;
    }
    if (hydratedSourceIdRef.current === initialSource.id) {
      return;
    }
    hydratedSourceIdRef.current = initialSource.id;

    const split = splitSourceConfigForHydration(
      initialSource.config as Record<string, unknown>,
      schemaPropertyNames
    );

    initialSchemaValuesRef.current = { ...split.schemaValues };

    setConnectorName(initialSource.name);
    setDescription(initialSource.description ?? "");
    setSelectedConnection(initialSource.connection);
    setConnectionInputValue(initialSource.connection?.name ?? "");
    setSchemaValues(split.schemaValues);
    setAdditionalProps(split.additionalProps);
    setAdditionalKeyCount(split.additionalKeyCount);
    setSignalCollectionName(split.signalCollectionName);
    setSignalVerified(!!split.signalCollectionName);
  }, [initialSource, connectorSchema, schemaPropertyNames]);

  const allSections = useMemo(() => {
    const sections: { id: string; label: string; type: "custom" | "schema" }[] = [
      { id: "connector-essentials", label: "Connector Essentials", type: "custom" },
    ];
    for (const group of orderedGroups) {
      const props = groupedProperties.get(group.name);
      if (props && props.length > 0) {
        sections.push({
          id: `group-${group.name.replace(/\s+/g, "-").toLowerCase()}`,
          label: group.name,
          type: "schema",
        });
      }
    }
    sections.push({ id: "additional-properties", label: "Additional Properties", type: "custom" });
    if (!hideSignalCollections) {
      sections.push({ id: "signal-collections", label: "Signal Collections", type: "custom" });
    }
    return sections;
  }, [orderedGroups, groupedProperties, hideSignalCollections]);

  useEffect(() => {
    if (layoutMode !== "jumplinks") return;

    const sectionIds = allSections.map((s) => s.id);
    const elements = sectionIds
      .map((id) => document.getElementById(id))
      .filter(Boolean) as HTMLElement[];

    if (elements.length === 0) return;

    const intersecting = new Set<string>();

    const observer = new IntersectionObserver(
      (entries) => {
        for (const entry of entries) {
          if (entry.isIntersecting) {
            intersecting.add(entry.target.id);
          } else {
            intersecting.delete(entry.target.id);
          }
        }
        const topmost = sectionIds.find((id) => intersecting.has(id));
        if (topmost && topmost !== activeSectionRef.current) {
          setActiveSection(topmost);
        }
      },
      { rootMargin: "0px 0px -60% 0px", threshold: 0 }
    );

    for (const el of elements) observer.observe(el);
    return () => observer.disconnect();
  }, [layoutMode, allSections]);

  const { data: sourceCatalog = [] } = useQuery<Catalog[], Error>({
    queryKey: ["sourceConnectorCatalog"],

    queryFn: async () => {
      const response = await fetchData<CatalogApiResponse>(catalogPath());
      return (response.components["source-connector"] ?? []).map((e) => ({
        ...e,
        role: "source",
      }));
    }
  });

  const { data: destinationCatalog = [] } = useQuery<Catalog[], Error>({
    queryKey: ["destinationConnectorCatalog"],

    queryFn: async () => {
      const response = await fetchData<CatalogApiResponse>(catalogPath());
      return (response.components["server-sink"] ?? []).map((entry) => ({
        ...entry,
        role: "destination",
      }));
    }
  });

  const catalog: Catalog[] = [...sourceCatalog, ...destinationCatalog];

  const { isLoading: isConnectionsLoading } = useResourceQuery<Connection[], Error>(
    "connections",
    () => fetchData<Connection[]>(connectionsPath()),
    {
      profile: "slow",
      onSuccess: (data) => {
        setConnections(
          data.map((conn) => ({
            ...conn,
            role: getConnectionRole(conn.type.toLowerCase(), catalog) || "",
          }))
        );
      },
    }
  );

  const selectedConnectionId = selectedConnection?.id;

  const {
    data: collections,
    isLoading: isCollectionsLoading,
    error: collectionsQueryError,
    refetch: refetchCollections,
  } = useQuery<TableData, Error>({
    queryKey: ["connection-collections", selectedConnectionId],

    queryFn: () =>
      fetchData<TableData>(connectionCollectionsPath(selectedConnectionId)),

    enabled: selectedConnectionId != null && !isDestination
  });

  const explorerReady =
    !isDestination &&
    selectedConnectionId != null &&
    !isCollectionsLoading &&
    collectionsQueryError == null &&
    collections != null;

  const explorerBinding = useMemo(
    () => resolveExplorerBinding(connectorSchema.properties, collections),
    [connectorSchema.properties, collections]
  );

  const omittedFilterNames = useMemo(() => {
    if (isDestination || selectedConnectionId == null) return new Set<string>();
    if (isCollectionsLoading) return new Set(candidateExplorerManagedProperties(connectorSchema.properties));
    if (collectionsQueryError != null || collections == null) return new Set<string>();
    return new Set(explorerBinding.managedProperties);
  }, [
    isDestination,
    selectedConnectionId,
    isCollectionsLoading,
    collectionsQueryError,
    collections,
    connectorSchema.properties,
    explorerBinding,
  ]);

  const includeSelectionKey = explorerBinding.includeProperties
    .map((name) => `${name}=${schemaValues[name] ?? ""}`)
    .join("\n");

  const explorerSelection = useMemo(
    () => selectionFromSchemaValues(schemaValues, explorerBinding),
    // includeSelectionKey is the include-list strings this selection is derived from.
    // eslint-disable-next-line react-hooks/exhaustive-deps
    [includeSelectionKey, explorerBinding]
  );

  const handleExplorerSelection = useCallback((selection: SelectedDataListItem | undefined) => {
    setSchemaValues((prev) => applyExplorerSelection(prev, selection, explorerBinding));
  }, [explorerBinding]);

  // Table Explorer is only for sources, not destinations
  const renderDataTableExplorer = useCallback(() => {
    if (isDestination) return null;
    if (!selectedConnection?.id) {
      return <TableExplorerNotice reason="connection" />;
    }
    if (isCollectionsLoading) {
      return (
        <FormFieldGroup>
         <Spinner aria-label="Table explorer" />
        </FormFieldGroup>
      );
    }
    if (collectionsQueryError != null || !explorerReady) {
      return (
        <TableExplorerNotice
          reason="unavailable"
          onRetry={() => {
            void refetchCollections();
          }}
        />
      );
    }
    return (
      <div className="table-explorer-section">
        <Content
          component="h3"
          id="field-group-data-table-id"
          className="table-explorer-section__title"
        >
          {t("connector.create.dataTableTitle", {
            val: getConnectorTypeName(connectorTypeString),
          })}
        </Content>
        <Content component="p" className="table-explorer-section__description">
          {t("connector.create.dataTableDescription", {
            val: explorerBinding.scopePhrase,
          })}
        </Content>
        <TableViewComponent
          collections={collections}
          binding={explorerBinding}
          setSelectedDataListItems={handleExplorerSelection}
          selectedDataListItems={explorerSelection}
          readOnly={readOnly}
        />
      </div>
    );
  }, [
    isDestination,
    selectedConnection?.id,
    isCollectionsLoading,
    collectionsQueryError,
    explorerReady,
    collections,
    explorerBinding,
    explorerSelection,
    handleExplorerSelection,
    readOnly,
    t,
    connectorTypeString,
    refetchCollections,
  ]);

  const baseSelectOptions = useMemo(
    () => getInitialSelectOptions(connections, dataType || connectorId),
    [connections, dataType, connectorId]
  );

  const selectOptions = useMemo(() => {
    if (!baseSelectOptions) return undefined;
    if (connectionFilterValue) {
      const filtered = baseSelectOptions.filter((o) =>
        String(o.children).toLowerCase().includes(connectionFilterValue.toLowerCase())
      );
      if (!filtered.length)
        return [{ isAriaDisabled: true, children: `No results found for "${connectionFilterValue}"`, value: "no-results" }];
      return filtered;
    }
    return baseSelectOptions;
  }, [baseSelectOptions, connectionFilterValue]);

  const handleNewConnectionFromModal = useCallback((connection: ConnectionConfig) => {
    setSelectedConnection(connection);
    setConnectionInputValue(connection.name || "");
  }, []);

  const createItemId = (value: unknown) =>
    `conn-typeahead-${String(value ?? "").replace(/\s+/g, "-")}`;

  const closeConnectionMenu = () => {
    setIsConnectionOpen(false);
    setFocusedItemIndex(null);
    setActiveItemId(null);
  };

  const selectConnectionOption = (value: string | number, content: string | number) => {
    setConnectionInputValue(String(content));
    setConnectionFilterValue("");
    setSelectedConnection({ id: value as number, name: content as string });
    setErrors((e) => ({ ...e, connection: undefined }));
    closeConnectionMenu();
  };

  const onConnectionSelect = (
    _e: React.MouseEvent<Element, MouseEvent> | undefined,
    value: string | number | undefined
  ) => {
    if (value && value !== "no-results") {
      const text = selectOptions?.find((o) => o.value === value)?.children;
      selectConnectionOption(value, text as string);
    }
  };

  const onConnectionInputChange = (_e: React.FormEvent<HTMLInputElement>, value: string) => {
    if (readOnly) return;
    setConnectionInputValue(value);
    setConnectionFilterValue(value);
    setFocusedItemIndex(null);
    setActiveItemId(null);
    if (value !== selectedConnection?.name) setSelectedConnection(undefined);
    if (value && !isConnectionOpen) setIsConnectionOpen(true);
  };

  const onConnectionInputKeyDown = (event: React.KeyboardEvent<HTMLInputElement>) => {
    if (readOnly) return;
    const focusedItem = focusedItemIndex !== null ? selectOptions?.[focusedItemIndex] : null;
    if (event.key === "Enter" && isConnectionOpen && focusedItem && focusedItem.value !== "no-results") {
      selectConnectionOption(focusedItem.value, focusedItem.children as string);
    } else if (event.key === "ArrowDown" || event.key === "ArrowUp") {
      event.preventDefault();
      if (!isConnectionOpen) setIsConnectionOpen(true);
      const opts = selectOptions || [];
      if (event.key === "ArrowDown") {
        const next = focusedItemIndex === null || focusedItemIndex >= opts.length - 1 ? 0 : focusedItemIndex + 1;
        setFocusedItemIndex(next);
        setActiveItemId(createItemId(opts[next]?.value));
      } else {
        const prev = focusedItemIndex === null || focusedItemIndex === 0 ? opts.length - 1 : focusedItemIndex - 1;
        setFocusedItemIndex(prev);
        setActiveItemId(createItemId(opts[prev]?.value));
      }
    }
  };

  const connectionToggle = (toggleRef: React.Ref<MenuToggleElement>) => (
    <MenuToggle
      ref={toggleRef}
      variant="typeahead"
      onClick={() => {
        if (readOnly) return;
        setIsConnectionOpen(!isConnectionOpen);
        connectionInputRef.current?.focus();
      }}
      isExpanded={isConnectionOpen}
      isFullWidth
      isDisabled={readOnly}
      status={errors.connection ? "danger" : undefined}
    >
      <TextInputGroup isPlain>
        <TextInputGroupMain
          value={connectionInputValue}
          onClick={() => !readOnly && !isConnectionOpen && setIsConnectionOpen(true)}
          onChange={onConnectionInputChange}
          onKeyDown={onConnectionInputKeyDown}
          id="conn-typeahead-input"
          autoComplete="off"
          innerRef={connectionInputRef}
          placeholder={t("connection:link.selectConnection")}
          {...(activeItemId && { "aria-activedescendant": activeItemId })}
          role="combobox"
          isExpanded={isConnectionOpen}
          readOnly={readOnly}
          {...(readOnly ? { readOnlyVariant: "plain" as const } : {})}
        />
        <TextInputGroupUtilities {...(!connectionInputValue || readOnly ? { style: { display: "none" } } : {})}>
          <Button
            variant="plain"
            onClick={() => {
              setSelectedConnection(undefined);
              setConnectionInputValue("");
              setConnectionFilterValue("");
              setFocusedItemIndex(null);
              setActiveItemId(null);
              connectionInputRef.current?.focus();
            }}
            aria-label="Clear"
            icon={<TimesIcon />}
          />
        </TextInputGroupUtilities>
      </TextInputGroup>
    </MenuToggle>
  );

  const handleSignalModalToggle = () => {
    setSignalCollectionNameVerify(signalCollectionName || "");
    setIsSignalModalOpen(!isSignalModalOpen);
    setSignalMissingConnection(false);
    setSignalVerified(false);
    setSignalCollectionNameError(undefined);
  };

  const verifySignalsHandler = async () => {
    setSignalVerified(false);
    const collectionName = signalCollectionNameVerify.trim();
    if (!collectionName) {
      setSignalCollectionNameError(t("source:signal.signalingCollectionField.required"));
      return;
    }
    setSignalCollectionNameError(undefined);
    setIsSignalLoading(true);
    if (!selectedConnection?.id) {
      setSignalMissingConnection(true);
      setIsSignalLoading(false);
      return;
    }
    const payload = {
      databaseType: getDatabaseType(connectorId),
      connectionId: selectedConnection.id,
      fullyQualifiedTableName: collectionName,
    };
    try {
      // A collection that does not exist is a successful answer, not a failure;
      // only a failed request throws.
      const result = await verifySignals<SignalDataCollectionVerifyResponse>(
        sourceSignalsVerifyPath(),
        payload
      );
      if (result?.exists) {
        setSignalVerified(true);
        addNotification(
          "success",
          "Signal verification successful",
          result.message || `Verified: ${collectionName}`
        );
      } else {
        addNotification(
          "danger",
          "Signal verification failed",
          result?.message || "Signal collection does not exist"
        );
      }
    } catch (error) {
      addNotification(
        "danger",
        "Signal verification failed",
        `Couldn't verify: ${requestErrorMessage(error)}`
      );
    }
    setIsSignalLoading(false);
  };

  const configureSignalCollection = () => {
    setSignalCollectionName(signalCollectionNameVerify.trim());
    setIsSignalModalOpen(false);
  };

  const handleSchemaFieldChange = useCallback((name: string, value: string) => {
    setSchemaValues((prev) => ({ ...prev, [name]: value }));
    setErrors((prev) => ({ ...prev, [name]: undefined }));
  }, []);

  const handleAdditionalAdd = () => {
    const key = `addprop-${additionalKeyCount}`;
    setAdditionalProps((prev) => new Map(prev).set(key, createEmptyAdditionalPropertyRow()));
    setAdditionalKeyCount((c) => c + 1);
  };

  const handleAdditionalDelete = (id: string) => {
    setAdditionalProps((prev) => {
      const next = new Map(prev);
      next.delete(id);
      return next;
    });
  };

  const handleAdditionalPatch = (id: string, patch: Partial<AdditionalPropertyRow>) => {
    setAdditionalProps((prev) => {
      const next = new Map(prev);
      const entry = next.get(id);
      if (entry) {
        next.set(id, { ...entry, ...patch });
      }
      return next;
    });
  };

  const handleValueKindChange = (id: string, kind: AdditionalPropertyValueKind) => {
    setAdditionalProps((prev) => {
      const next = new Map(prev);
      const entry = next.get(id);
      if (entry) {
        next.set(id, additionalRowWithNewValueKind(entry, kind));
      }
      return next;
    });
  };

  const validate = useCallback((): boolean => {
    if (readOnly) return true;
    const newErrors: Record<string, string | undefined> = {};
    if (!connectorName.trim()) {
      newErrors["connector-name"] = t("statusMessage:smartEditor.connectorNameRequired", `${connectorTypeLabel} name is required`);
    } else if (Array.isArray(existingNames) && existingNames.includes(connectorName.trim())) {
      const isEditing = initialSource && initialSource.name === connectorName.trim();
      if (!isEditing) {
        newErrors["connector-name"] = t("statusMessage:smartEditor.nameExists", {
          defaultValue: "{{label}} with name '{{name}}' already exists",
          label: connectorTypeLabel,
          name: connectorName.trim(),
        });
      }
    }
    if (!selectedConnection) newErrors.connection = t("statusMessage:smartEditor.connectionRequired", "Connection is required");

    for (const prop of connectorSchema.properties) {
      if (prop.display.group === "Connection Advanced Ssl") {
        continue;
      }
      if (prop.display.group === "Connection" && prop.name !== "topic.prefix") {
        continue;
      }
      if (omittedFilterNames.has(prop.name)) {
        continue;
      }
      if (prop.required && !effectiveSchemaValues[prop.name]?.trim()) {
        if (!allDependants.has(prop.name)) {
          newErrors[prop.name] = `${prop.display.label} is required`;
        }
      }
    }

    const additionalValidation = validateAdditionalPropertyRows(
      additionalProps,
      effectiveSchemaValues
    );
    setAdditionalErrorRowIds(additionalValidation.rowIdsWithErrors);
    setAdditionalRowErrorCodes(additionalValidation.rowErrorCodes);

    setErrors(newErrors);
    const hasSchemaErrors = Object.values(newErrors).some(Boolean);
    const valid = !hasSchemaErrors && !additionalValidation.hasErrors;

    if (!valid) {
      const sections = collectValidationErrorSectionLabels(
        newErrors,
        additionalValidation.rowIdsWithErrors,
        orderedGroups,
        groupedProperties,
        t
      );
      lastValidationFailureBodyRef.current = formatValidationFailureNotificationBody(sections, t);
    } else {
      lastValidationFailureBodyRef.current = "";
    }

    if (!valid && layoutMode === "jumplinks") {
      const targetId = getFirstJumplinkValidationErrorElementId(
        newErrors,
        additionalValidation.rowIdsWithErrors,
        orderedGroups,
        groupedProperties
      );

      if (targetId) {
        requestAnimationFrame(() => {
          requestAnimationFrame(() => {
            scrollJumplinkValidationTargetIntoView(targetId);
          });
        });
      }
    }

    return valid;
  }, [
    readOnly,
    layoutMode,
    connectorName,
    connectorTypeLabel,
    selectedConnection,
    effectiveSchemaValues,
    connectorSchema.properties,
    additionalProps,
    allDependants,
    orderedGroups,
    groupedProperties,
    omittedFilterNames,
    t,
    existingNames,
    initialSource,
  ]);

  const getLastValidationFailureBody = useCallback(
    () => lastValidationFailureBodyRef.current || t("connector.form.validationFailedGeneric"),
    [t]
  );

  const handleSubmit = useCallback(() => {
    if (readOnly) return;
    if (!validate()) {
      addNotification("danger", "Validation failed", getLastValidationFailureBody());
      return;
    }

    const additionalValidation = validateAdditionalPropertyRows(
      additionalProps,
      effectiveSchemaValues
    );

    const config: Record<string, string | number | boolean> = {
      ...buildSchemaConfigPayload({
        properties: connectorSchema.properties,
        schemaValues,
        initialSchemaValues: initialSchemaValuesRef.current,
        isEdit: !!initialSource,
        tableManagedIncludeListNames: new Set<string>(),
      }),
    };

    Object.assign(config, additionalValidation.additionalFlat);

    if (signalCollectionName) config["signal.data.collection"] = signalCollectionName;

    const payload: Record<string, unknown> = {
      name: connectorName,
      description,
      type: initialSource?.type ?? connectorId,
      schema: initialSource?.schema ?? "schema321",
      vaults: initialSource?.vaults ?? [],
      ...(selectedConnection ? { connection: selectedConnection } : {}),
      config,
    };
    if (initialSource) {
      payload.id = initialSource.id;
    }
    onSubmit(payload);

  }, [
    readOnly,
    validate,
    getLastValidationFailureBody,
    addNotification,
    schemaValues,
    effectiveSchemaValues,
    additionalProps,
    signalCollectionName,
    connectorName,
    description,
    connectorId,
    selectedConnection,
    onSubmit,
    initialSource,
    connectorSchema.properties,
  ]);

  React.useImperativeHandle(
    ref,
    () => ({ validate, submit: handleSubmit, getLastValidationFailureBody }),
    [validate, handleSubmit, getLastValidationFailureBody]
  );

  const renderConnectorEssentials = () => (
    <Form isWidthLimited>
      <FormGroup label={t("form.field.type", { val: connectorTypeLabel })} isRequired fieldId="connector-type-field">
        <Split hasGutter>
          <SplitItem>
            <ConnectorImage connectorType={dataType || connectorId} size={35} />
          </SplitItem>
          <SplitItem>
            <Content component="p">{getConnectorTypeName(dataType || connectorId)}</Content>
          </SplitItem>
        </Split>
      </FormGroup>

      <FormGroup label={t("form.field.name", { val: connectorTypeLabel })} isRequired fieldId="connector-name-field">
        <TextInput
          id="connector-name"
          value={connectorName}
          onChange={(_e, val) => {
            setConnectorName(val);
            setErrors((e) => ({ ...e, "connector-name": undefined }));
          }}
          validated={errors["connector-name"] ? "error" : "default"}
          readOnly={readOnly}
          {...(readOnly ? { readOnlyVariant: "plain" as const } : {})}
        />
        {errors["connector-name"] && (
          <FormHelperText>
            <HelperText>
              <HelperTextItem icon={<ExclamationCircleIcon />} variant="error">
                {errors["connector-name"]}
              </HelperTextItem>
            </HelperText>
          </FormHelperText>
        )}
      </FormGroup>

      <FormGroup label={t("form.field.description.label")} fieldId="connector-description-field">
        <TextInput
          id="connector-description"
          value={description}
          onChange={(_e, val) => setDescription(val)}
          readOnly={readOnly}
          {...(readOnly ? { readOnlyVariant: "plain" as const } : {})}
        />
        <FormHelperText>
          <HelperText>
            <HelperTextItem>{t("form.field.description.helper", { val: isDestination ? "destination" : "source" })}</HelperTextItem>
          </HelperText>
        </FormHelperText>
      </FormGroup>

      <FormGroup label={t("connection:link.connectionFieldLabel", { val: connectorTypeLabel })} isRequired fieldId="connector-connection-field">
        <InputGroup>
          <InputGroupItem isFill>
            <Select
              id="conn-typeahead-select"
              isOpen={isConnectionOpen}
              selected={selectedConnection}
              onSelect={onConnectionSelect}
              onOpenChange={(open) => !open && closeConnectionMenu()}
              toggle={connectionToggle}
              variant="typeahead"
            >
              <SelectList id="conn-typeahead-listbox">
                {isConnectionsLoading ? (
                  <>
                    <SelectOption isDisabled><Skeleton /></SelectOption>
                    <SelectOption isDisabled><Skeleton /></SelectOption>
                  </>
                ) : (
                  selectOptions?.map((opt, idx) => (
                    <SelectOption
                      key={opt.value || opt.children}
                      isFocused={focusedItemIndex === idx}
                      icon={opt.icon}
                      className={opt.className}
                      id={createItemId(opt.value)}
                      {...opt}
                      ref={null}
                    />
                  ))
                )}
              </SelectList>
            </Select>
          </InputGroupItem>
          {!readOnly && (
          <InputGroupItem>
            <Button
              variant="control"
              icon={<PlusIcon />}
              onClick={() => setIsConnectionModalOpen(true)}
            >
              {t("connection:link.createConnection")}
            </Button>
          </InputGroupItem>
          )}
        </InputGroup>
        {errors.connection ? (
          <FormHelperText>
            <HelperText>
              <HelperTextItem icon={<ExclamationCircleIcon />} variant="error">
                {errors.connection}
              </HelperTextItem>
            </HelperText>
          </FormHelperText>
        ) : (
          <FormHelperText>
            <HelperText>
              <HelperTextItem>{t("connection:link.helperText")}</HelperTextItem>
            </HelperText>
          </FormHelperText>
        )}
      </FormGroup>
    </Form>
  );

  const renderSchemaGroup = (groupName: string) => {
    const props = groupedProperties.get(groupName);
    if (!props || props.length === 0) return null;
    const omittedPropertyNames =
      groupName === "Filters" && omittedFilterNames.size > 0 ? omittedFilterNames : undefined;
    return (
      <SchemaGroupSection
        properties={props}
        values={schemaValues}
        onChange={handleSchemaFieldChange}
        errors={errors}
        allValues={effectiveSchemaValues}
        dependencyMap={dependencyMap}
        allDependantNames={allDependants}
        readOnly={readOnly}
        omittedPropertyNames={omittedPropertyNames}
      />
    );
  };

  const renderAdditionalProperties = () => (
    <div style={{ paddingTop: "10px" }}>
      <AdditionalPropertiesRows
        fieldIdPrefix="addprop"
        viewMode={readOnly}
        properties={additionalProps}
        rowIdsWithErrors={additionalErrorRowIds}
        rowErrorCodes={additionalRowErrorCodes}
        onDeleteRow={handleAdditionalDelete}
        onPatchRow={handleAdditionalPatch}
        onValueKindChange={handleValueKindChange}
      />
      {!readOnly && (
        <Button variant="secondary" icon={<PlusIcon />} onClick={handleAdditionalAdd} style={{ marginTop: "15px" }}>
          {t("form.addFieldButton", "Add property")}
        </Button>
      )}
    </div>
  );

  const renderSignalCollections = () => {
    const isConnectionSelected = !!selectedConnection;
    const disabledTooltip = t("source:signal.connectionRequiredTooltip", {
      defaultValue: "Please select a connection before setting up signaling",
    });

    const setupButton = (
      <Button
        variant="secondary"
        icon={signalCollectionName ? <CheckCircleIcon style={{ color: "#3D7318" }} /> : <PlusIcon />}
        onClick={handleSignalModalToggle}
        isDisabled={!isConnectionSelected}
        style={{ marginTop: "15px" }}
      >
        {t("source:signal.setupSignaling")}
      </Button>
    );

    return (
      <>
        {readOnly ? (
          <Content component="p">
            {signalCollectionName
              ? `${t("source:signal.signalingCollectionField.label", { defaultValue: "Signaling collection" })}: ${signalCollectionName}`
              : t("source:signal.notConfigured", {
                  defaultValue: `Signaling is not configured for this ${isDestination ? "destination" : "source"}.`,
                })}
          </Content>
        ) : !isConnectionSelected ? (
          <Tooltip content={disabledTooltip}>
            <span style={{ display: "inline-block" }}>{setupButton}</span>
          </Tooltip>
        ) : (
          setupButton
        )}
      </>
    );
  };

  const renderJumpLinksLayout = () => (
    <div className="jumplinks-layout">
      <div className="jumplinks-sidebar">
        <JumpLinks
          isVertical
          label="Form sections"
          expandable={{ default: "expandable", md: "nonExpandable" }}
        >
          {allSections.map((section) => (
            <JumpLinksItem
              key={section.id}
              href={`#${section.id}`}
              isActive={activeSection === section.id}
              onClick={(e) => {
                e.preventDefault();
                setActiveSection(section.id);
                document
                  .getElementById(section.id)
                  ?.scrollIntoView({ behavior: "smooth", block: "start" });
              }}
            >
              {section.label}
            </JumpLinksItem>
          ))}
        </JumpLinks>
      </div>
      <div className="jumplinks-content">
        {/* Connector Essentials */}
        <section id="connector-essentials">
          <Content component="h2" className="jumplinks-section-title">
            Connector Essentials
          </Content>
          {renderConnectorEssentials()}
        </section>

        {/* Schema groups */}
        {orderedGroups.map((group) => {
          const props = groupedProperties.get(group.name);
          if (!props || props.length === 0) return null;
          const sectionId = `group-${group.name.replace(/\s+/g, "-").toLowerCase()}`;
          return (
            <section key={group.name} id={sectionId} className="jumplinks-section-bordered">
              <Content component="h2" className="jumplinks-section-title">
                {group.name}
              </Content>
              <Content component="p" className="jumplinks-section-description">
                {group.description}
              </Content>
              {group.name === "Filters" ? renderDataTableExplorer() : null}
              {renderSchemaGroup(group.name)}
            </section>
          );
        })}

        {/* Additional Properties */}
        <section id="additional-properties" className="jumplinks-section-bordered">
          <Content component="h2" className="jumplinks-section-title">
            Additional Properties
          </Content>
          <Content component="p" className="jumplinks-section-description">
            Add custom configuration properties not listed in the schema above.
          </Content>
          {renderAdditionalProperties()}
        </section>

        {/* Signal Collections */}
        {!hideSignalCollections && (
          <section id="signal-collections" className="jumplinks-section-bordered">
             <Content component="h2" className="jumplinks-section-title">
           Signal collections
          </Content>
          <Content component="p" className="jumplinks-section-description">
            To enable the signaling capability, set the Signaling collection name and confirm that databse DDL has ben execulted.
          </Content>
            {renderSignalCollections()}
          </section>
        )}
        <div style={{ paddingBottom: "300px" }} />
      </div>
    </div>
  );

  const tabSections = useMemo(() => {
    const tabs: { id: string; label: string; groupName?: string }[] = [];
    for (const group of orderedGroups) {
      const props = groupedProperties.get(group.name);
      if (props && props.length > 0) {
        tabs.push({
          id: `group-${group.name.replace(/\s+/g, "-").toLowerCase()}`,
          label: group.name,
          groupName: group.name,
        });
      }
    }
    tabs.push({ id: "additional-properties", label: "Additional Properties" });
    return tabs;
  }, [orderedGroups, groupedProperties]);

  const renderTabsLayout = () => (
    <div className="tabs-layout" style={{ maxWidth: "900px", margin: "0 auto" }}>
      <Card className="custom-card-body">
        <CardBody isFilled>
          {renderConnectorEssentials()}
          <div style={{ marginTop: "1.5rem" }}>
            <FormFieldGroup
              header={
                <FormFieldGroupHeader
                  titleText={{
                    text: <span style={{ fontWeight: 500 }}>Configuration</span>,
                    id: "field-group-configuration-id",
                  }}
                  titleDescription="Configure the connector properties organized by category."
                />
              }
            >
              <Tabs
                activeKey={activeTabKey}
                onSelect={(_e, key) => setActiveTabKey(key as number)}
                aria-label="Schema configuration tabs"
              >
                {tabSections.map((tab, idx) => (
                  <Tab
                    key={tab.id}
                    eventKey={idx}
                    title={<TabTitleText>{tab.label}</TabTitleText>}
                  >
                    <div style={{ paddingTop: "1rem" }}>
                      {tab.groupName === "Filters" ? renderDataTableExplorer() : null}
                      {tab.groupName
                        ? renderSchemaGroup(tab.groupName)
                        : renderAdditionalProperties()}
                    </div>
                  </Tab>
                ))}
              </Tabs>
            </FormFieldGroup>
          </div>

          {!hideSignalCollections && (
            <div style={{ marginTop: "1rem" }}>
              {renderSignalCollections()}
            </div>
          )}
        </CardBody>
      </Card>
    </div>
  );

  return (
    <>
      {!readOnly && (
        <div className="schema-form-layout-toggle">
          <ToggleGroup aria-label="Switch between jump links and tabs layout">
            <ToggleGroupItem
              icon={<ThLargeIcon />}
              text="Jump Links"
              aria-label="Jump links layout"
              buttonId="jumplinks-layout"
              isSelected={layoutMode === "jumplinks"}
              onChange={() => setLayoutMode("jumplinks")}
            />
            <ToggleGroupItem
              icon={<ListIcon />}
              text="Tabs"
              aria-label="Tabs layout"
              buttonId="tabs-layout"
              isSelected={layoutMode === "tabs"}
              onChange={() => setLayoutMode("tabs")}
            />
          </ToggleGroup>
        </div>
      )}

      {layoutMode === "jumplinks" ? renderJumpLinksLayout() : renderTabsLayout()}

      <CreateConnectionModal
        isConnectionModalOpen={isConnectionModalOpen}
        handleConnectionModalToggle={() => setIsConnectionModalOpen(false)}
        selectedConnectionType={isDestination ? "destination" : "source"}
        resourceId={connectorId}
        setSelectedConnection={handleNewConnectionFromModal}
      />

      <Modal
        variant={ModalVariant.medium}
        isOpen={isSignalModalOpen}
        onClose={handleSignalModalToggle}
        aria-labelledby="signal-modal-title"
      >
        <ModalHeader
          title={t("source:signal.title")}
          labelId="signal-modal-title"
          description={t("source:signal.modelDescription")}
        />
        <ModalBody tabIndex={0}>
          {signalMissingConnection && (
            <Alert
              variant="danger"
              isInline
              isPlain
              title={t("source:signal.errorMsg", { val: { connectorType: isDestination ? "destination" : "source" } })}
              style={{ paddingBottom: "15px" }}
            />
          )}
          <Form isWidthLimited>
            <FormGroup label={t("source:signal.signalingCollectionField.label")} isRequired fieldId="signaling-collection-name">
              <TextInput
                id="signaling-collection-name"
                value={signalCollectionNameVerify}
                validated={signalCollectionNameError ? "error" : "default"}
                onChange={(_e, val) => {
                  setSignalCollectionNameVerify(val);
                  setSignalCollectionNameError(undefined);
                  setSignalVerified(false);
                }}
                onBlur={() => {
                  if (!signalCollectionNameVerify.trim()) {
                    setSignalCollectionNameError(t("source:signal.signalingCollectionField.required"));
                  }
                }}
              />
              {signalCollectionNameError && (
                <FormHelperText>
                  <HelperText>
                    <HelperTextItem icon={<ExclamationCircleIcon />} variant="error">
                      {signalCollectionNameError}
                    </HelperTextItem>
                  </HelperText>
                </FormHelperText>
              )}
            </FormGroup>
            <FormGroup label={t("source:signal.ddlQuery")} fieldId="ddl-query-name">
              <ClipboardCopy
                isReadOnly
                hoverTip={t("copy")}
                clickTip={signalCopyTooltip}
                onCopy={handleSignalQueryCopy}
              >
                {signalCollectionSetupQuery}
              </ClipboardCopy>
            </FormGroup>
          </Form>
        </ModalBody>
        <ModalFooter>
          {signalVerified ? (
            <PermissionButton permission="source:write" variant="primary" isLoading={isSignalLoading} onClick={configureSignalCollection}>
              {t("done")}
            </PermissionButton>
          ) : (
            <PermissionButton
              permission="source:write"
              variant="primary"
              isLoading={isSignalLoading}
              isDisabled={!signalCollectionNameVerify.trim()}
              onClick={verifySignalsHandler}
            >
              {t("verify")}
            </PermissionButton>
          )}
          <Button variant="link" onClick={handleSignalModalToggle}>
            {t("cancel")}
          </Button>
        </ModalFooter>
      </Modal>
    </>
  );
});

CreateSchemaForm.displayName = "CreateSchemaForm";
export default CreateSchemaForm;
