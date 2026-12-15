import { screen } from "@testing-library/react";
import { expect, test, vi } from "vitest";
import App from "./App";
import { render } from "./__test__/unit/test-utils";

vi.mock("./config", async (importOriginal) => {
  const actual = await importOriginal<typeof import("./config")>();
  return {
    ...actual,
    getOidcIssuer: () => "",
    getOidcClientId: () => "",
    isOidcConfigured: () => false,
  };
});

test("renders the App", () => {
  render(<App />, { withMemoryRouter: false, withSuspense: true });

  const dbzLogo = screen.getByAltText("Debezium Logo");
  expect(dbzLogo).toBeInTheDocument();
});
