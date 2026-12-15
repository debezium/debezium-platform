import { screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { describe, expect, it, vi, afterEach } from "vitest";
import { Route, Routes } from "react-router-dom";
import { PipelineDetails } from "./PipelineDetails";
import { render } from "../../__test__/unit/test-utils";
import { fetchData } from "../../apis/apis";
import { IdentityProvider, type Identity } from "../../auth/identity";

const { mockNavigate, mockPipeline } = vi.hoisted(() => ({
  mockNavigate: vi.fn(),
  mockPipeline: {
    id: 123,
    name: "test-pipeline",
    description: "",
    source: { id: 1 },
    destination: { id: 2 },
    transforms: [],
    logLevel: "INFO",
    logLevels: {},
  },
}));

vi.mock("react-router-dom", async () => {
  const actual = await vi.importActual("react-router-dom");
  return {
    ...actual,
    useNavigate: () => mockNavigate,
  };
});

vi.mock("./PipelineOverview", () => ({
  default: () => <div>Overview content</div>,
}));

vi.mock("./PipelineLog", () => ({
  default: () => <div>Logs content</div>,
}));

vi.mock("./PipelineDesignerEdit", () => ({
  PipelineDesignerEdit: () => <div>Edit content</div>,
}));

vi.mock("./PipelineAction", () => ({
  default: () => <div>Action content</div>,
}));

vi.mock("./PipelineMonitoring", () => ({
  default: () => <div>Monitoring content</div>,
}));

vi.mock("./PipelineSnapshots", () => ({
  default: () => <div>Snapshots content</div>,
}));

vi.mock("../../apis/snapshots", () => ({
  getSnapshotProgress: vi.fn(() =>
    Promise.resolve({
      data: { type: null, status: "IDLE", globalProgress: null, tables: [] },
    })
  ),
  subscribeSnapshotProgress: vi.fn(() => () => undefined),
  getSnapshotHistory: vi.fn(),
  getSnapshotHistoryDetail: vi.fn(),
}));

vi.mock("../../apis/apis", () => ({
  fetchData: vi.fn().mockResolvedValue(mockPipeline),
}));

vi.mock("@support/featureFlag", async () => {
  const actual = await vi.importActual<typeof import("@support/featureFlag")>(
    "@support/featureFlag"
  );

  return {
    ...actual,
    isPipelineTabEnabled: vi.fn(actual.isPipelineTabEnabled),
    getEnabledPipelineTabs: vi.fn(actual.getEnabledPipelineTabs),
  };
});

import {
  getEnabledPipelineTabs,
  isPipelineTabEnabled,
} from "@support/featureFlag";

const renderPipelineDetails = (initialEntry: string) =>
  render(
    <Routes>
      <Route
        path="/pipeline/:pipelineId/:detailsTab"
        element={<PipelineDetails />}
      />
    </Routes>,
    { initialEntries: [initialEntry] }
  );

describe("PipelineDetails feature gating", () => {
  it("shows enabled hidden tabs by default", async () => {
    vi.mocked(isPipelineTabEnabled).mockImplementation(
      (tab) => tab !== "monitoring"
    );
    vi.mocked(getEnabledPipelineTabs).mockReturnValue([
      "overview",
      "action",
      "logs",
      "edit",
    ]);

    renderPipelineDetails("/pipeline/123/overview");

    expect(await screen.findByText("Overview content")).toBeInTheDocument();
    expect(screen.getByText("Actions")).toBeInTheDocument();
    expect(screen.getByText("Logs")).toBeInTheDocument();
    expect(screen.queryByText("Monitoring")).not.toBeInTheDocument();
  });

  it("hides the monitoring tab when PipelineMonitoring is disabled", async () => {
    vi.mocked(isPipelineTabEnabled).mockImplementation(
      (tab) => tab !== "monitoring"
    );
    vi.mocked(getEnabledPipelineTabs).mockReturnValue([
      "overview",
      "action",
      "logs",
      "edit",
    ]);

    renderPipelineDetails("/pipeline/123/overview");

    expect(await screen.findByText("Overview content")).toBeInTheDocument();
    expect(screen.queryByText("Monitoring")).not.toBeInTheDocument();
    expect(screen.queryByText("Monitoring content")).not.toBeInTheDocument();
  });

  it("redirects direct monitoring URLs when PipelineMonitoring is disabled", async () => {
    vi.mocked(isPipelineTabEnabled).mockImplementation(
      (tab) => tab !== "monitoring"
    );
    vi.mocked(getEnabledPipelineTabs).mockReturnValue([
      "overview",
      "action",
      "logs",
      "edit",
    ]);

    renderPipelineDetails("/pipeline/123/monitoring");

    expect(await screen.findByText("Overview content")).toBeInTheDocument();
    expect(mockNavigate).toHaveBeenCalledWith(
      "/pipeline/123/overview",
      { replace: true }
    );
  });

  it("hides action and logs tabs when those features are disabled", async () => {
    vi.mocked(isPipelineTabEnabled).mockImplementation(
      (tab) => !["monitoring", "action", "logs"].includes(tab)
    );
    vi.mocked(getEnabledPipelineTabs).mockReturnValue(["overview", "edit"]);

    renderPipelineDetails("/pipeline/123/overview");

    expect(await screen.findByText("Overview content")).toBeInTheDocument();
    expect(screen.queryByText("Actions")).not.toBeInTheDocument();
    expect(screen.queryByText("Logs")).not.toBeInTheDocument();
  });

  it("shows gated tabs when all related features are enabled", async () => {
    vi.mocked(isPipelineTabEnabled).mockReturnValue(true);
    vi.mocked(getEnabledPipelineTabs).mockReturnValue([
      "overview",
      "action",
      "monitoring",
      "logs",
      "edit",
    ]);

    renderPipelineDetails("/pipeline/123/monitoring");

    expect(await screen.findByText("Monitoring")).toBeInTheDocument();
    expect(screen.getByText("Monitoring content")).toBeInTheDocument();
    expect(screen.getByText("Actions")).toBeInTheDocument();
    expect(screen.getByText("Logs")).toBeInTheDocument();
  });

  it("explains a missing permission on a hoverable disabled tab", async () => {
    const user = userEvent.setup();
    const viewer: Identity = {
      iamEnabled: true,
      status: "ready",
      displayName: "Viewer",
      roles: ["dmp-viewer"],
      permissions: ["pipeline:read", "monitoring:read"],
    };
    vi.mocked(isPipelineTabEnabled).mockReturnValue(true);
    vi.mocked(getEnabledPipelineTabs).mockReturnValue([
      "overview",
      "action",
      "monitoring",
      "logs",
      "snapshots",
      "edit",
    ]);

    render(
      <IdentityProvider value={viewer}>
        <Routes>
          <Route
            path="/pipeline/:pipelineId/:detailsTab"
            element={<PipelineDetails />}
          />
        </Routes>
      </IdentityProvider>,
      { initialEntries: ["/pipeline/123/overview"] }
    );

    const logs = await screen.findByRole("tab", { name: "Logs" });
    expect(logs).toHaveAttribute("aria-disabled", "true");
    expect(logs).not.toBeDisabled();

    const monitoring = screen.getByRole("tab", { name: "Monitoring" });
    expect(monitoring).not.toHaveAttribute("aria-disabled", "true");

    await user.hover(logs);
    expect(await screen.findByRole("tooltip")).toHaveTextContent("pipeline:logs");
  });
});

describe("PipelineDetails API failure", () => {
  afterEach(() => {
    vi.mocked(fetchData).mockResolvedValue(mockPipeline);
  });

  it("shows the API error empty state with retry when pipeline fetch fails", async () => {
    vi.mocked(fetchData).mockRejectedValue(new Error("Internal Server Error"));

    renderPipelineDetails("/pipeline/123/overview");

    expect(
      await screen.findByRole("heading", { name: "Failed to load" })
    ).toBeInTheDocument();
    expect(
      screen.getByText("Error: Internal Server Error")
    ).toBeInTheDocument();
    expect(screen.getByRole("button", { name: /refresh/i })).toBeInTheDocument();
    expect(
      screen.getByRole("button", { name: /go to pipelines/i })
    ).toBeInTheDocument();
    expect(screen.queryByText("Overview content")).not.toBeInTheDocument();
  });
});
