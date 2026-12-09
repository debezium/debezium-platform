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
  it("uses a compact avatar toggle like the masthead user menu", () => {
    renderAvatar();
    const toggle = screen.getByRole("button", { name: "Alice Martin" });
    expect(toggle).not.toHaveClass("pf-m-full-height");
    expect(toggle.querySelector(".pf-v6-c-avatar")).toHaveClass("pf-m-sm");
  });

  it("shows the signed-in person, their roles, and sign out", async () => {
    const user = userEvent.setup();
    renderAvatar();

    await user.click(screen.getByRole("button", { name: "Alice Martin" }));
    expect(screen.getByText("alice.martin@example.com")).toBeInTheDocument();
    expect(screen.getByText("Roles")).toBeInTheDocument();
    expect(screen.getByText("editor")).toBeInTheDocument();
    expect(screen.getByText("finance-team")).toBeInTheDocument();
    const identity = screen.getByRole("menuitem", { name: /Alice Martin/ });
    expect(identity).toBeDisabled();
    expect(identity.closest("li")).toHaveClass("user-avatar-info");
    expect(screen.getByRole("menuitem", { name: "Sign out" })).toBeInTheDocument();
    expect(screen.queryByRole("menuitem", { name: "My profile" })).not.toBeInTheDocument();
    expect(screen.queryByRole("menuitem", { name: "User management" })).not.toBeInTheDocument();
  });

  it("keeps a long role list inside the menu", async () => {
    const user = userEvent.setup();
    const roles = [
      "debezium-platform-administrator",
      "pipeline-operator",
      "source-catalog-editor",
      "destination-manager",
      "vault-secret-reader",
    ];
    render(
      <UserAvatar
        displayName="Alice Martin"
        email="alice.martin@example.com"
        roles={roles}
        onSignOut={vi.fn()}
      />
    );

    await user.click(screen.getByRole("button", { name: "Alice Martin" }));

    for (const role of roles) {
      expect(screen.getByText(role)).toBeInTheDocument();
    }
    expect(document.querySelector(".user-avatar-menu")).toHaveClass("user-avatar-menu");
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
