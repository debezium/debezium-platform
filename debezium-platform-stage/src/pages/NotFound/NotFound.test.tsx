import { screen } from "@testing-library/react";
import { describe, it, expect, vi, beforeEach } from "vitest";
import { NotFound } from "./NotFound";
import { useData } from "../../appLayout/AppContext";
import { render } from "../../__test__/unit/test-utils";

const { mockNavigate } = vi.hoisted(() => ({ mockNavigate: vi.fn() }));

vi.mock("react-router-dom", async () => {
  const actual = await vi.importActual("react-router-dom");
  return {
    ...actual,
    useNavigate: () => mockNavigate,
  };
});

vi.mock("../../appLayout/AppContext", () => ({
  useData: vi.fn(),
}));

describe("NotFound Component", () => {
  beforeEach(() => {
    mockNavigate.mockClear();
    window.history.replaceState(null, "");
    vi.mocked(useData).mockReturnValue({
      darkMode: false,
      navigationCollapsed: false,
      setDarkMode: vi.fn(),
      glassMode: false,
      setGlassMode: vi.fn(),
      updateNavigationCollapsed: vi.fn(),
    });
  });

  it("renders the component with correct content", () => {
    render(<NotFound />);

    expect(
      screen.getByText(
        "We didn't find a page that matches the address you navigated to.",
      ),
    ).toBeInTheDocument();
    expect(screen.getByText("Return to homepage")).toBeInTheDocument();
  });
});
