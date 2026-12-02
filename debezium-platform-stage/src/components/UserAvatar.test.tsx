import { screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { describe, it, expect, vi } from "vitest";
import UserAvatar from "./UserAvatar";
import { render } from "../__test__/unit/test-utils";

const renderAvatar = (onSignOut = vi.fn()) => {
  render(
    <UserAvatar
      displayName="Alice Martin"
      email="alice.martin@example.com"
      roles={["editor", "finance-team"]}
      onSignOut={onSignOut}
    />
  );
  return onSignOut;
};

describe("UserAvatar", () => {
  it("shows the signed-in person, their roles, and sign out", async () => {
    const user = userEvent.setup();
    renderAvatar();

    await user.click(screen.getByRole("button", { name: "Alice Martin" }));
    expect(screen.getByText("alice.martin@example.com")).toBeInTheDocument();
    expect(screen.getByText("Roles: editor, finance-team")).toBeInTheDocument();
    expect(screen.getByRole("menuitem", { name: "Sign out" })).toBeInTheDocument();
    expect(screen.queryByRole("menuitem", { name: "My profile" })).not.toBeInTheDocument();
    expect(screen.queryByRole("menuitem", { name: "User management" })).not.toBeInTheDocument();
  });

  it("closes the menu from the toggle and via Escape", async () => {
    const user = userEvent.setup();
    renderAvatar();

    const toggle = screen.getByRole("button", { name: "Alice Martin" });
    await user.click(toggle);
    await waitFor(() => expect(toggle).toHaveAttribute("aria-expanded", "true"));

    await user.click(toggle);
    await waitFor(() => expect(toggle).toHaveAttribute("aria-expanded", "false"));

    await user.click(toggle);
    await user.keyboard("{Escape}");
    await waitFor(() => expect(toggle).toHaveAttribute("aria-expanded", "false"));
  });

  it("signs out and closes the menu", async () => {
    const user = userEvent.setup();
    const onSignOut = renderAvatar();

    const toggle = screen.getByRole("button", { name: "Alice Martin" });
    await user.click(toggle);
    await user.click(screen.getByRole("menuitem", { name: "Sign out" }));

    expect(onSignOut).toHaveBeenCalledTimes(1);
    await waitFor(() => expect(toggle).toHaveAttribute("aria-expanded", "false"));
  });
});
