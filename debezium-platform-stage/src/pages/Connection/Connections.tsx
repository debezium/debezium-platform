import * as React from "react";
import { Button, Card, Content, ContentVariants, EmptyState, MenuToggle, MenuToggleElement, PageSection, SearchInput, Select, SelectList, SelectOption, Spinner, ToggleGroup, Toolbar, ToolbarContent, ToolbarGroup, ToolbarItem } from "@patternfly/react-core";
import { FilterIcon, RhUiAddCircleIcon, RhUiInfrastructureIcon } from "@patternfly/react-icons";
import EmptyStatus from "../../components/EmptyStatus";
import { useNavigate } from "react-router-dom";
// import { useData } from "../../appLayout/AppContext";
import { useTranslation } from "react-i18next";
import ApiError from "@components/ApiError";
import { Connection, Destination, fetchData, Source } from "src/apis";
import { useQuery } from "@tanstack/react-query";
import { useResourceQuery } from "src/hooks/useResourceQuery";

import _, { debounce } from "lodash";
import PageHeader from "@components/PageHeader";
import { useState } from "react";
import { getConnectionRole } from "@utils/helpers";
import ConnectionTable from "@components/ConnectionTable";
import { Catalog, CatalogApiResponse } from "src/apis/types";
import { FeatureGate } from "@components/FeatureGate";
import { catalogPath, sourcesPath, destinationsPath, connectionsPath } from "../../apis/endpoints";
import { PermissionButton } from "../../auth/PermissionButton";

export interface IConnectionsProps {
  sampleProp?: string;
}
export interface connectionsList extends Connection {
  role: string;
}

const Connections: React.FunctionComponent<IConnectionsProps> = () => {
  const navigate = useNavigate();
  const { t } = useTranslation();

  const navigateTo = (url: string) => {
    navigate(url);
  };

  const connectionsType = ['All connections', 'Source', 'Destination'];
  const [connectionsTypeIsExpanded, setConnectionsTypeIsExpanded] = useState(false);
  const [connectionsTypeSelected, setConnectionsTypeSelected] = useState('');

  const onConnectionsTypeToggle = () => {
    setConnectionsTypeIsExpanded(!connectionsTypeIsExpanded);
  };

  const onConnectionsTypeSelect = (
    _event: React.MouseEvent<Element, MouseEvent> | undefined,
    selection: string | number | undefined
  ) => {
    setConnectionsTypeSelected(selection ? String(selection) : "");
    setConnectionsTypeIsExpanded(false);
  };

  type FilterField = "name" | "type";
  const FILTER_OPTIONS: { value: FilterField; label: string }[] = [
    { value: "name", label: "Name" },
    { value: "type", label: "Type" },
  ];
  const [filterField, setFilterField] = useState<FilterField>("name");
  const [isFilterSelectOpen, setIsFilterSelectOpen] = useState(false);

  const onFilterFieldSelect = React.useCallback(
    (_event: React.MouseEvent<Element, MouseEvent> | undefined, value: string | number | undefined) => {
      setFilterField((value as FilterField) ?? "name");
      setIsFilterSelectOpen(false);
      onClear();
    },
    // eslint-disable-next-line react-hooks/exhaustive-deps
    []
  );

  const [searchQuery, setSearchQuery] = useState<string>("");

  const {
    data: sourceList = [],
    error: sourcesError,
    isLoading: isSourcesLoading,
    retry: retrySources,
  } = useResourceQuery<Source[], Error>(
    "sources",
    () => fetchData<Source[]>(sourcesPath())
  );

  const {
    data: destinationList = [],
    error: destinationsError,
    isLoading: isDestinationsLoading,
    retry: retryDestinations,
  } = useResourceQuery<Destination[], Error>(
    "destinations",
    () => fetchData<Destination[]>(destinationsPath())
  );

  const {
    data: connectionsList = [],
    error,
    isLoading: isConnectionsLoading,
    retry: retryResource,
  } = useResourceQuery<Connection[], Error>(
    "connections",
    () => fetchData<Connection[]>(connectionsPath())
  );

  const retryAll = React.useCallback(() => {
    retrySources();
    retryDestinations();
    retryResource();
  }, [retrySources, retryDestinations, retryResource]);

  const { data: sourceCatalog = [] } = useQuery<Catalog[], Error>({
    queryKey: ["sourceConnectorCatalog"],

    queryFn: async () => {
      const response = await fetchData<CatalogApiResponse>(
        catalogPath()
      );
      return (response.components["source-connector"] ?? []).map((e) => ({
        ...e,
        role: "source",
      }));
    }
  });

  const { data: destinationCatalog = [] } = useQuery<Catalog[], Error>({
    queryKey: ["destinationConnectorCatalog"],

    queryFn: async () => {
      const response = await fetchData<CatalogApiResponse>(
        catalogPath()
      );
      return (response.components["server-sink"] ?? []).map((entry) => ({
        ...entry,
        role: "destination",
      }));
    }
  });

  const catalog: Catalog[] = React.useMemo(
    () => [...sourceCatalog, ...destinationCatalog],
    [sourceCatalog, destinationCatalog]
  );

  const searchResult = React.useMemo(() => {
    const withRole = connectionsList.map((conn) => ({
      ...conn,
      role: getConnectionRole(conn.type.toLowerCase(), catalog) || "",
    }));

    let result = withRole;
    if (searchQuery.length > 0) {
      result = result.filter((o) =>
        o[filterField].toLowerCase().includes(searchQuery.toLowerCase())
      );
    }
    if (connectionsTypeSelected === 'Source') {
      result = result.filter((conn) => conn.role === 'source');
    } else if (connectionsTypeSelected === 'Destination') {
      result = result.filter((conn) => conn.role === 'destination');
    } else {
      result = _.sortBy(result, (o) => o.name.toLowerCase());
    }

    return result;
  }, [connectionsTypeSelected, connectionsList, searchQuery, filterField, catalog]);

  const onClear = () => {
    onSearch?.("");
    setConnectionsTypeSelected('');
  };

  // Debounce the search query state update
  const debouncedSetSearchQuery = React.useMemo(
    () => debounce((value: string) => {
      setSearchQuery(value);
    }, 700),
    []
  );

  // Cleanup debounced function on unmount
  React.useEffect(() => {
    return () => {
      debouncedSetSearchQuery.cancel();
    };
  }, [debouncedSetSearchQuery]);

  const onSearch = React.useCallback(
    (value: string) => {
      debouncedSetSearchQuery(value);
    },
    [debouncedSetSearchQuery]
  );

  return (
    <div data-tour="connection-page" style={{ position: "relative", flex: 1, display: "flex", flexDirection: "column", maxHeight: "100%" }}>
      <FeatureGate flag="Connection">
      {error ? (
        <ApiError
          errorType="large"
          title={t("statusMessage:apis.connectionErrorTitle", {
            val: t("navigation.connection"),
          })}
          description={t("statusMessage:apis.connectionErrorDescription")}
          onRetry={retryAll}
          secondaryActions={
            <>
              <Button variant="link" onClick={() => navigateTo("/pipeline")}>
                {t("goTo", { val: t("pipeline:pipeline") })}
              </Button>
              <Button variant="link" onClick={() => navigateTo("/source")}>
                {t("goTo", { val: t("source:source") })}
              </Button>
              <Button variant="link" onClick={() => navigateTo("/destination")}>
                {t("goTo", { val: t("destination:destination") })}
              </Button>
            </>
          }
        />
      ) : (
        <>
          {isConnectionsLoading ? (
            <EmptyState
              headingLevel="h4"
              icon={Spinner}
            />
          ) : (
            <>
              {connectionsList.length > 0 ? (
                <>
                  <PageHeader
                    title={"Connection"}
                    description={t("connection:page.description")}
                  />
                  <PageSection>
                    <Card className="destination-card">
                      <Toolbar
                        id="toolbar-sticky"
                        className="custom-toolbar"
                        isSticky
                      >
                        <ToolbarContent>
                          <ToolbarGroup variant="filter-group">
                            <ToolbarItem>
                              <Select
                                toggle={(toggleRef: React.Ref<MenuToggleElement>) => (
                                  <MenuToggle
                                    ref={toggleRef}
                                    icon={<FilterIcon />}
                                    onClick={() => setIsFilterSelectOpen((prev) => !prev)}
                                    isExpanded={isFilterSelectOpen}
                                    style={{ width: "120px" } as React.CSSProperties}
                                  >
                                    {FILTER_OPTIONS.find((o) => o.value === filterField)?.label ?? "Name"}
                                  </MenuToggle>
                                )}
                                onSelect={onFilterFieldSelect}
                                onOpenChange={setIsFilterSelectOpen}
                                selected={filterField}
                                isOpen={isFilterSelectOpen}
                              >
                                <SelectList>
                                  {FILTER_OPTIONS.map((option) => (
                                    <SelectOption key={option.value} value={option.value}>
                                      {option.label}
                                    </SelectOption>
                                  ))}
                                </SelectList>
                              </Select>
                            </ToolbarItem>
                            <ToolbarItem>
                              <SearchInput
                                aria-label={`Search connections by ${filterField}`}
                                placeholder={t("findBy",{val: filterField})}
                                value={searchQuery}
                                onChange={(_event, value) => onSearch(value)}
                                onClear={onClear}
                              />
                            </ToolbarItem>
                            
                          </ToolbarGroup>
                          <ToolbarGroup>
                                <ToolbarItem>
                              <Select
                                toggle={(toggleRef: React.Ref<MenuToggleElement>) => (
                                  <MenuToggle
                                    ref={toggleRef}
                                    onClick={() => onConnectionsTypeToggle()}
                                    isExpanded={connectionsTypeIsExpanded}
                                    style={{ width: "160px" } as React.CSSProperties}
                                  >
                                    {connectionsTypeSelected || "All connections"}
                                  </MenuToggle>
                                )}
                                onSelect={onConnectionsTypeSelect}
                                onOpenChange={(isOpen) => setConnectionsTypeIsExpanded(isOpen)}
                                selected={connectionsTypeSelected}
                                isOpen={connectionsTypeIsExpanded}
                              >
                                <SelectList>
                                  {connectionsType.map((option, index) => (
                                    <SelectOption key={index} value={option}>
                                      {option}
                                    </SelectOption>
                                  ))}
                                </SelectList>
                              </Select>
                            </ToolbarItem>
                          </ToolbarGroup>
                          <ToolbarItem>
                            <ToggleGroup aria-label="Icon variant toggle group">
                              <PermissionButton
                                permission={["connection:write", "catalog:read"]}
                                variant="primary"
                                icon={<RhUiAddCircleIcon />}
                                onClick={() =>
                                  navigateTo("/connections/catalog")
                                }
                              >
                                {t("addButton", {
                                  val: "connection",
                                })}
                              </PermissionButton>
                            </ToggleGroup>
                          </ToolbarItem>

                          <ToolbarGroup align={{ default: "alignEnd" }}>
                            <ToolbarItem>
                              <Content component={ContentVariants.small}>
                                {searchQuery.length > 0 || connectionsTypeSelected
                                  ? `${searchResult.length} ${t("of")} ${connectionsList.length} ${t("items")}`
                                  : `${connectionsList.length} ${t("items")}`}
                              </Content>
                            </ToolbarItem>
                          </ToolbarGroup>
                        </ToolbarContent>
                      </Toolbar>

                      <ConnectionTable
                        data={searchResult}
                        sourceList={sourceList}
                        destinationList={destinationList}
                        catalog={catalog}
                        onClear={onClear}
                        sourcesError={sourcesError}
                        isSourcesLoading={isSourcesLoading}
                        retrySources={retrySources}
                        destinationsError={destinationsError}
                        isDestinationsLoading={isDestinationsLoading}
                        retryDestinations={retryDestinations}
                      />
                    </Card>
                  </PageSection>
                </>
              ) : (
                <PageSection style={{ position: "relative", minHeight: "100%", overflow: "hidden" }} isFilled>

                  <div className="vault_overlay">

                    <EmptyStatus
                      heading={t("emptyState.title", {
                        val: t("connection:connection"),
                      })}
                      primaryMessage={t("emptyState.description", {
                        val: t("connection:connection"),
                      })}
                      secondaryMessage=""
                      icon={RhUiInfrastructureIcon as React.ComponentType<unknown>}
                      primaryAction={
                        <PermissionButton permission={["connection:write", "catalog:read"]} variant="primary" icon={<RhUiAddCircleIcon />} onClick={() => navigateTo("/connections/catalog")}>
                          {t("addButton", { val: t("connection:connection") })}
                        </PermissionButton>
                      }
                      secondaryActions={
                        <>
                          <Button variant="link" onClick={() => navigateTo("/pipeline")}>
                            {t("pipeline")}
                          </Button>
                          <Button variant="link" onClick={() => navigateTo("/source")}>
                            {t("source")}
                          </Button>
                          <Button variant="link" onClick={() => navigateTo("/destination")}>
                            {t("destination")}
                          </Button>

                        </>
                      }
                    />

                  </div>
                </PageSection>
              )}
            </>
          )}
        </>
      )}
      </FeatureGate>
    </div>
  );
};

export { Connections };
