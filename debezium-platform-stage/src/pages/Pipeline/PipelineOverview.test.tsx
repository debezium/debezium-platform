import { describe, it, expect, vi } from "vitest";
import { render } from "../../__test__/unit/test-utils";
import { fireEvent, screen, within } from "@testing-library/react";
import { destinationPageNavState } from "@destinationPage/destinationPageNavigation";
import PipelineOverview from "./PipelineOverview";

const hoisted = vi.hoisted(() => ({ navigate: vi.fn() }));

vi.mock("react-router-dom", async (importOriginal) => {
  const mod = await importOriginal<typeof import("react-router-dom")>();
  return {
    ...mod,
    useNavigate: () => hoisted.navigate,
  };
});

vi.mock("src/config", () => ({
  getBackendUrl: () => "",
}));

vi.mock("@components/pipelineDesigner/CompositionFlow", () => ({
  __esModule: true,
  default: (props: unknown) => (
    <div data-testid="composition-flow">{JSON.stringify(props)}</div>
  ),
}));

vi.mock("../../appLayout/AppContext", () => ({
  useData: () => ({
    darkMode: false,
    navigationCollapsed: false,
    setDarkMode: vi.fn(),
    updateNavigationCollapsed: vi.fn(),
  }),
}));

describe("PipelineOverview", () => {
  it("renders pipeline overview with source and destination details", async () => {
    const pipeline = {
      id: 2,
      name: "p2",
      description: "",
      errorMessage: "",
      status: "RUNNING" as const,
      source: { id: 2, name: "test-cass" },
      destination: { id: 2, name: "test-infi" },
      transforms: [],
      logLevel: "INFO",
      logLevels: {},
    };

    render(
      <PipelineOverview
        pipelineId="2"
        activeTabKey="overview"
        pipeline={pipeline}
      />
    );

    expect(await screen.findByText("Pipeline composition")).toBeInTheDocument();
    expect(screen.queryByText("Snapshot")).not.toBeInTheDocument();
    expect(await screen.findByText("test-cass")).toBeInTheDocument();
    expect(await screen.findByText("test-infi")).toBeInTheDocument();
    expect(await screen.findByTestId("composition-flow")).toBeInTheDocument();
  });

  it("shows snapshot progress on the overview while a snapshot is active", () => {
    const pipeline = {
      id: 2,
      name: "p2",
      description: "",
      errorMessage: "",
      status: "RUNNING" as const,
      source: { id: 2, name: "test-cass" },
      destination: { id: 2, name: "test-infi" },
      transforms: [],
      logLevel: "INFO",
      logLevels: {},
    };

    render(
      <PipelineOverview
        pipelineId="2"
        activeTabKey="overview"
        pipeline={pipeline}
        snapshotProgress={{
          type: "INITIAL",
          status: "RUNNING",
          globalProgress: { totalTables: 12, completedTables: 7, percentage: 58.3 },
          tables: [],
          startedAt: new Date().toISOString(),
          elapsedSeconds: 10,
        }}
      />
    );

    expect(screen.getByText("Snapshot")).toBeInTheDocument();
    expect(screen.getByText("Running")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "View details" })).toBeInTheDocument();
  });

  it("opens the destination edit form from the overview Edit button", async () => {
    hoisted.navigate.mockClear();
    const pipeline = {
      id: 2,
      name: "p2",
      description: "",
      errorMessage: "",
      status: "RUNNING" as const,
      source: { id: 2, name: "test-cass" },
      destination: { id: 2, name: "test-infi" },
      transforms: [],
      logLevel: "INFO",
      logLevels: {},
    };

    render(
      <PipelineOverview
        pipelineId="2"
        activeTabKey="overview"
        pipeline={pipeline}
      />
    );

    expect(await screen.findByText("test-infi")).toBeInTheDocument();
    const destinationCard = screen.getByText("Destinations").closest(".pf-v6-c-card");
    expect(destinationCard).not.toBeNull();
    fireEvent.click(within(destinationCard as HTMLElement).getByRole("button", { name: "Edit" }));

    expect(hoisted.navigate).toHaveBeenCalledWith("/destination/2?state=edit", {
      state: destinationPageNavState.edit,
    });
  });
});


