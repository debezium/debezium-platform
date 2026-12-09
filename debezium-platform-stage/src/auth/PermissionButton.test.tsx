import { screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { describe, expect, it, vi } from "vitest";
import { render } from "../__test__/unit/test-utils";
import { IdentityProvider, type Identity } from "./identity";
import { PermissionButton } from "./PermissionButton";

const reader: Identity = {
  iamEnabled: true,
  status: "ready",
  displayName: "Alice Martin",
  roles: [],
  permissions: ["pipeline:read"],
};

describe("PermissionButton", () => {
  it("runs the action when the caller has the permission", async () => {
    const onClick = vi.fn();
    render(<PermissionButton permission="pipeline:write" onClick={onClick}>Edit</PermissionButton>);

    await userEvent.click(screen.getByRole("button", { name: "Edit" }));
    expect(onClick).toHaveBeenCalledTimes(1);
  });

  it("keeps a denied action focusable and explains the missing permission", async () => {
    const user = userEvent.setup();
    const onClick = vi.fn();
    render(
      <IdentityProvider value={reader}>
        <PermissionButton permission="pipeline:write" onClick={onClick}>
          Edit
        </PermissionButton>
      </IdentityProvider>
    );

    const button = screen.getByRole("button", { name: "Edit" });
    expect(button).toHaveAttribute("aria-disabled", "true");
    expect(button).not.toBeDisabled();

    await user.tab();
    expect(button).toHaveFocus();

    const tip = await screen.findByRole("tooltip");
    expect(tip).toHaveTextContent("pipeline:write");
    expect(button.getAttribute("aria-describedby")).toBe(tip.getAttribute("id"));

    await user.click(button);
    expect(onClick).not.toHaveBeenCalled();
  });
});
