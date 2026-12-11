/* eslint-disable @typescript-eslint/no-explicit-any */
import { fireEvent, screen, waitFor } from "@testing-library/react";
import { describe, it, expect, vi, beforeEach } from "vitest";
import { Connections } from "./Connections";
import { useQuery } from "@tanstack/react-query";
import { useDeleteData } from "src/apis";
import { useNotification } from "../../appLayout/AppNotificationContext";
import connectionsMock from "../../__mocks__/data/Connections.json";
import sourcesMock from "../../__mocks__/data/Sources.json";
import destinationsMock from "../../__mocks__/data/Destinations.json";
import type { Catalog } from "../../apis/types";
import { render } from "../../__test__/unit/test-utils";

vi.mock("react-router-dom", () => ({
  useNavigate: () => vi.fn(),
}));

vi.mock("@tanstack/react-query", async (importOriginal) => {
  const mod = await importOriginal<typeof import("@tanstack/react-query")>();
  return {
    ...mod,
    useQuery: vi.fn(),
    QueryClient: class MockQueryClient {
      invalidateQueries = vi.fn();
    },
  };
});

vi.mock("src/apis", () => ({
  useDeleteData: vi.fn(),
}));

vi.mock("../../hooks/useResourceQuery", async () => {
  const { useQuery } = await import("@tanstack/react-query");
  return {
    useResourceQuery: (...args: any[]) => {
      const result = (useQuery as any)(...args) ?? {};
      return {
        consecutiveFailures: 0,
        hasPollingStopped: Boolean(result.error),
        retry: vi.fn(),
        ...result,
      };
    },
  };
});

vi.mock("../../appLayout/AppContext", () => ({
  useData: () => ({
    darkMode: false,
    navigationCollapsed: false,
    setDarkMode: vi.fn(),
    updateNavigationCollapsed: vi.fn(),
  }),
}));

vi.mock("../../appLayout/AppNotificationContext", () => ({
  useNotification: vi.fn(),
}));

const sourceCatalogForRole: Catalog[] = [
  {
    class: "mariadb",
    name: "MariaDB",
    description: "",
    descriptor: "",
    role: "source",
  },
];

describe("Connections", () => {
  beforeEach(() => {
    vi.clearAllMocks();
    vi.mocked(useDeleteData).mockReturnValue({
      mutate: vi.fn(),
    } as any);
    vi.mocked(useNotification).mockReturnValue({
      addNotification: vi.fn(),
    } as any);
  });

  const queryName = (key: unknown): unknown => {
    if (typeof key === "string") return key;
    if (Array.isArray(key)) return key[0];
    if (key && typeof key === "object" && "queryKey" in key) {
      const queryKey = (key as { queryKey: unknown }).queryKey;
      return Array.isArray(queryKey) ? queryKey[0] : queryKey;
    }
    return key;
  };

  const mockQueriesLoaded = (connections: typeof connectionsMock) => {
    vi.mocked(useQuery).mockImplementation((key: unknown) => {
      const name = queryName(key);
      if (name === "sources") {
        return { data: sourcesMock, error: null, isLoading: false } as any;
      }
      if (name === "destinations") {
        return { data: destinationsMock, error: null, isLoading: false } as any;
      }
      if (name === "connections") {
        return { data: connections, error: null, isLoading: false } as any;
      }
      if (name === "sourceConnectorCatalog") {
        return { data: sourceCatalogForRole, error: null, isLoading: false } as any;
      }
      return { data: undefined, error: null, isLoading: false } as any;
    });
  };

  it("shows loading state while connections are loading", () => {
    vi.mocked(useQuery).mockImplementation((key: unknown) => {
      if (queryName(key) === "connections") {
        return { data: undefined, error: null, isLoading: true } as any;
      }
      return { data: undefined, error: null, isLoading: false } as any;
    });
    render(<Connections />);
    expect(screen.getByRole("progressbar")).toBeInTheDocument();
  });

  it("shows API error when connections query fails", () => {
    vi.mocked(useQuery).mockImplementation((key: unknown) => {
      if (queryName(key) === "connections") {
        return {
          data: undefined,
          error: new Error("boom"),
          isLoading: false,
        } as any;
      }
      return { data: undefined, error: null, isLoading: false } as any;
    });
    render(<Connections />);
    expect(
      screen.getByText("Failed to load Connections")
    ).toBeInTheDocument();
    expect(
      screen.getByText("Check your connection and try again.")
    ).toBeInTheDocument();
  });

  it("renders empty state when there are no connections", () => {
    mockQueriesLoaded([]);
    render(<Connections />);
    expect(screen.getByText("No connection available")).toBeInTheDocument();
    expect(
      screen.getByText(/No connection is configured for this cluster yet/),
    ).toBeInTheDocument();
  });

  it("renders connection rows when data is loaded", async () => {
    mockQueriesLoaded(connectionsMock);
    render(<Connections />);
    await waitFor(() => {
      expect(screen.getByText("mariaconnection")).toBeInTheDocument();
      expect(screen.getByText("kinesis-connection")).toBeInTheDocument();
      expect(screen.getByText("2 Items")).toBeInTheDocument();
    });
  });

  it("filters connections by debounced search", async () => {
    mockQueriesLoaded(connectionsMock);
    render(<Connections />);
    const searchInput = screen.getByPlaceholderText(/find by name/i);
    fireEvent.change(searchInput, { target: { value: "kinesis" } });
    await waitFor(
      () => {
        expect(screen.getByText("kinesis-connection")).toBeInTheDocument();
        expect(screen.queryByText("mariaconnection")).not.toBeInTheDocument();
      },
      { timeout: 3000 },
    );
  });

  it("shows no-results search state then clears search", async () => {
    mockQueriesLoaded(connectionsMock);
    render(<Connections />);
    const searchInput = screen.getByPlaceholderText(/find by name/i);
    fireEvent.change(searchInput, { target: { value: "zzz" } });
    await waitFor(
      () => {
        expect(screen.getByText("No matching connection is present.")).toBeInTheDocument();
        expect(screen.getByText("Clear search")).toBeInTheDocument();
      },
      { timeout: 3000 },
    );
    fireEvent.click(screen.getByText("Clear search"));
    await waitFor(
      () => {
        expect(searchInput).toHaveValue("");
        expect(screen.getByText("2 Items")).toBeInTheDocument();
      },
      { timeout: 3000 },
    );
  });
});
