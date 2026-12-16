/* eslint-disable @typescript-eslint/no-explicit-any */
import { act, fireEvent, screen, waitFor } from "@testing-library/react";
import { describe, it, expect, vi, beforeEach } from "vitest";
import { useQuery } from "@tanstack/react-query";
import { createPost, editPut, fetchData } from "src/apis";
import { EditConnection } from "./EditConnection";
import { render } from "../../__test__/unit/test-utils";

const hoisted = vi.hoisted(() => ({ search: "" }));

vi.mock("react-router-dom", async (importOriginal) => {
  const mod = await importOriginal<typeof import("react-router-dom")>();
  return {
    ...mod,
    useNavigate: () => vi.fn(),
    useParams: () => ({ connectionId: "1" }),
    useSearchParams: () => [new URLSearchParams(hoisted.search), vi.fn()],
  };
});

vi.mock("@tanstack/react-query", async (importOriginal) => {
  const mod = await importOriginal<typeof import("@tanstack/react-query")>();
  return { ...mod, useQuery: vi.fn() };
});

vi.mock("src/apis", async (importOriginal) => {
  const mod = await importOriginal<typeof import("src/apis")>();
  const createPost = vi.fn();
  const editPut = vi.fn();
  const unwrap = async (
    response: { error?: string; data?: unknown } | undefined
  ) => {
    if (response?.error) {
      throw new Error(response.error);
    }
    return response?.data;
  };
  return {
    ...mod,
    editPut,
    createPost,
    fetchData: vi.fn(),
    useCreateResource: () => ({
      mutateAsync: async ({
        url,
        payload,
        fallback,
      }: {
        url: string;
        payload: unknown;
        fallback?: string;
      }) => unwrap(await createPost(url, payload, fallback)),
    }),
    useUpdateResource: () => ({
      mutateAsync: async ({
        url,
        payload,
        fallback,
      }: {
        url: string;
        payload: unknown;
        fallback?: string;
      }) => unwrap(await editPut(url, payload, fallback)),
    }),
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

const CONNECTION = {
  id: 1,
  name: "orders-db",
  type: "POSTGRES",
  description: "Primary OLTP database",
  config: { hostname: "db.example.com" },
};

const MATCHING_SCHEMA = [
  {
    type: "POSTGRES",
    schema: {
      type: "object",
      title: "PostgreSQL",
      description: "PostgreSQL connection properties",
      required: ["hostname"],
      additionalProperties: { type: "string" },
      properties: { hostname: { type: "string", title: "Hostname" } },
    },
  },
];

/** A schema list that does not contain the connection's type. */
const UNRELATED_SCHEMA = [{ ...MATCHING_SCHEMA[0], type: "MYSQL" }];

const mockApi = (schemas: unknown) => {
  vi.mocked(fetchData).mockImplementation((async (url: string) =>
    url.endsWith("/api/connections/schemas") ? schemas : CONNECTION) as any);
};

const input = (id: string) => document.getElementById(id) as HTMLInputElement;

const lastPutPayload = () =>
  vi.mocked(editPut).mock.calls[0]?.[1] as Record<string, unknown> | undefined;

describe("EditConnection description field", () => {
  beforeEach(() => {
    vi.clearAllMocks();
    hoisted.search = "state=edit";
    vi.mocked(useQuery).mockReturnValue({
      data: [],
      error: null,
      isLoading: false,
    } as any);
    vi.mocked(editPut).mockResolvedValue({
      data: CONNECTION,
      error: undefined,
    } as any);
    vi.mocked(createPost).mockResolvedValue({
      data: { valid: true },
      error: undefined,
    } as any);
  });

  it("seeds the saved description into the edit form (schema-matched connection)", async () => {
    mockApi(MATCHING_SCHEMA);
    render(<EditConnection />);
    await waitFor(() =>
      expect(input("connection-description")).toHaveValue(
        "Primary OLTP database",
      ),
    );
  });

  it("seeds the saved description when no schema matches the connection type", async () => {
    mockApi(UNRELATED_SCHEMA);
    render(<EditConnection />);
    await waitFor(() =>
      expect(input("connection-description")).toHaveValue(
        "Primary OLTP database",
      ),
    );
  });

  it("keeps the existing description in the payload when it is not edited", async () => {
    mockApi(UNRELATED_SCHEMA);
    render(<EditConnection />);
    await waitFor(() =>
      expect(input("connection-description")).toHaveValue(
        "Primary OLTP database",
      ),
    );

    fireEvent.submit(document.getElementById("create-connection-form")!);

    await waitFor(() => expect(lastPutPayload()).toBeDefined());
    expect(lastPutPayload()).toMatchObject({
      name: "orders-db",
      description: "Primary OLTP database",
    });
  });

  // A successful save flips the page back to view mode, so each of these
  // renders its own form rather than submitting twice.
  const editDescriptionAndSubmit = async (value: string) => {
    mockApi(UNRELATED_SCHEMA);
    render(<EditConnection />);
    await waitFor(() =>
      expect(input("connection-description")).toHaveValue(
        "Primary OLTP database",
      ),
    );
    fireEvent.change(input("connection-description"), { target: { value } });
    fireEvent.submit(document.getElementById("create-connection-form")!);
    await waitFor(() => expect(lastPutPayload()).toBeDefined());
  };

  it("sends an edited description", async () => {
    await editDescriptionAndSubmit("Replica used for reporting");
    expect(lastPutPayload()).toMatchObject({
      description: "Replica used for reporting",
    });
  });

  it("sends an empty string once the description is cleared", async () => {
    await editDescriptionAndSubmit("");
    expect(lastPutPayload()).toMatchObject({ description: "" });
  });

  // The schema-backed path builds the PUT payload in a different branch, and it
  // is the path every real connector takes, so it needs its own assertion.
  it("sends the description on the schema-backed path, without leaking it into config", async () => {
    mockApi(MATCHING_SCHEMA);
    render(<EditConnection />);
    await waitFor(() =>
      expect(input("connection-description")).toHaveValue(
        "Primary OLTP database",
      ),
    );

    fireEvent.change(input("connection-description"), {
      target: { value: "Replica used for reporting" },
    });

    // With a schema present the connection must be validated before saving.
    fireEvent.click(screen.getByText("Validate"));
    await waitFor(() =>
      expect(
        vi
          .mocked(createPost)
          .mock.calls.some(([url]) => String(url).endsWith("/validate")),
      ).toBe(true),
    );
    const validatePayload = vi
      .mocked(createPost)
      .mock.calls.find(([url]) => String(url).endsWith("/validate"))?.[1] as any;
    expect(validatePayload).toMatchObject({
      description: "Replica used for reporting",
    });

    fireEvent.submit(document.getElementById("create-connection-form")!);
    await waitFor(() => expect(lastPutPayload()).toBeDefined());

    const payload = lastPutPayload()!;
    expect(payload).toMatchObject({
      type: "POSTGRES",
      name: "orders-db",
      description: "Replica used for reporting",
    });
    expect(payload.config).toEqual({ hostname: "db.example.com" });
    expect(payload.config).not.toHaveProperty("description");
  });

  it("renders the description as read-only text in view mode", async () => {
    hoisted.search = "state=view";
    mockApi(UNRELATED_SCHEMA);
    render(<EditConnection />);
    await waitFor(() =>
      expect(screen.getByText("Primary OLTP database")).toBeInTheDocument(),
    );
    expect(input("connection-description")).toBeNull();
  });

  it("opens in view mode when the URL does not set state", async () => {
    hoisted.search = "";
    mockApi(UNRELATED_SCHEMA);
    render(<EditConnection />);
    await waitFor(() =>
      expect(screen.getByText("Primary OLTP database")).toBeInTheDocument(),
    );
    expect(input("connection-description")).toBeNull();
  });
});

function deferred<T>() {
  let resolve!: (value: T) => void;
  let reject!: (reason?: unknown) => void;
  const promise = new Promise<T>((res, rej) => {
    resolve = res;
    reject = rej;
  });
  return { promise, resolve, reject };
}

describe("EditConnection load race", () => {
  beforeEach(() => {
    vi.clearAllMocks();
    hoisted.search = "state=edit";
    vi.mocked(useQuery).mockReturnValue({
      data: [],
      error: null,
      isLoading: false,
    } as any);
  });

  const holdConnectionLoads = (schemas: unknown) => {
    const first = deferred<typeof CONNECTION>();
    const second = deferred<typeof CONNECTION>();
    let connectionGets = 0;
    vi.mocked(fetchData).mockImplementation((async (url: string) => {
      if (String(url).endsWith("/api/connections/schemas")) {
        return schemas;
      }
      connectionGets += 1;
      return connectionGets === 1 ? first.promise : second.promise;
    }) as any);
    return {
      first,
      second,
      connectionGets: () => connectionGets,
    };
  };

  it("keeps a newer successful load when an earlier request fails", async () => {
    const loads = holdConnectionLoads(MATCHING_SCHEMA);
    render(<EditConnection />);

    await waitFor(() => expect(loads.connectionGets()).toBe(2));
    await act(async () => {
      loads.second.resolve(CONNECTION);
    });

    await waitFor(() =>
      expect(input("connection-name")).toHaveValue("orders-db"),
    );

    await act(async () => {
      loads.first.reject(new Error("obsolete failure"));
    });

    expect(input("connection-name")).toHaveValue("orders-db");
    expect(screen.queryByText("obsolete failure")).not.toBeInTheDocument();
  });

  it("still shows an error when the current request fails", async () => {
    const loads = holdConnectionLoads(MATCHING_SCHEMA);
    render(<EditConnection />);

    await waitFor(() => expect(loads.connectionGets()).toBe(2));
    await act(async () => {
      loads.second.reject(new Error("current failure"));
    });

    expect(await screen.findByText("current failure")).toBeInTheDocument();

    await act(async () => {
      loads.first.resolve({ ...CONNECTION, name: "stale-name" });
    });

    expect(screen.getByText("current failure")).toBeInTheDocument();
    expect(screen.queryByDisplayValue("stale-name")).not.toBeInTheDocument();
  });
});
