import { screen } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import { render } from "../__test__/unit/test-utils";
import TableExplorerNotice from "./TableExplorerNotice";

describe("TableExplorerNotice", () => {
  it("says why the explorer could not be loaded when the conductor gave a reason", () => {
    render(
      <TableExplorerNotice
        reason="unavailable"
        detail="The platform could not read the credentials of vault 'db'."
        onRetry={() => undefined}
      />
    );

    expect(screen.getByText("The platform could not read the credentials of vault 'db'.")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Try again" })).toBeInTheDocument();
  });

  it("shows no reason when none was given, and none when no connection is selected", () => {
    const { rerender } = render(<TableExplorerNotice reason="unavailable" onRetry={() => undefined} />);
    expect(screen.queryByText(/could not read/)).not.toBeInTheDocument();

    rerender(<TableExplorerNotice reason="connection" detail="not shown" />);
    expect(screen.queryByText("not shown")).not.toBeInTheDocument();
  });
});
