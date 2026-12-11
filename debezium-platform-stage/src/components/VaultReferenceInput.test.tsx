import { fireEvent, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { http, HttpResponse } from "msw";
import { useState } from "react";
import { Controller, useForm } from "react-hook-form";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { render } from "../__test__/unit/test-utils";
import { server } from "../__mocks__/server";
import VaultReferenceInput from "./VaultReferenceInput";

// The simulated conductor has two vaults: ecommerce (username, password) and kafka (password).

/** A field held the way most forms of Stage hold one: the value in state, set on change. */
const Field = ({ initial = "", onKeyDown }: { initial?: string; onKeyDown?: () => void }) => {
  const [value, setValue] = useState(initial);
  return (
    <VaultReferenceInput
      aria-label="Password"
      value={value}
      onChange={(_event, next) => setValue(next)}
      onKeyDown={onKeyDown}
    />
  );
};

/** A field held the way the connection forms hold one: by react-hook-form. */
const HookFormField = ({ onSubmit }: { onSubmit: (data: { password: string }) => void }) => {
  const { control, handleSubmit } = useForm<{ password: string }>({
    defaultValues: { password: "" },
  });
  return (
    <form onSubmit={(event) => void handleSubmit(onSubmit)(event)}>
      <Controller
        name="password"
        control={control}
        render={({ field }) => <VaultReferenceInput aria-label="Password" {...field} />}
      />
      <button type="submit">Save</button>
    </form>
  );
};

/** Types a value, with the caret at its end or at the given place. */
const type = (value: string, caret = value.length) =>
  fireEvent.change(screen.getByLabelText("Password"), {
    target: { value, selectionStart: caret, selectionEnd: caret },
  });

describe("VaultReferenceInput", () => {
  beforeEach(() => {
    vi.clearAllMocks();
  });

  it("is a plain text field that asks the conductor nothing until ${ is typed", async () => {
    const asked = vi.fn();
    server.use(
      http.get("*/api/vaults/settings", () => {
        asked();
        return HttpResponse.json({ enabled: true });
      })
    );
    render(<Field />);

    type("postgres");

    expect(screen.getByRole("textbox", { name: "Password" })).toHaveValue("postgres");
    await new Promise((resolve) => setTimeout(resolve, 50));
    expect(asked).not.toHaveBeenCalled();
    expect(screen.queryByRole("listbox")).not.toBeInTheDocument();
  });

  it("lists the keys of the registered vaults when ${ is typed", async () => {
    render(<Field />);

    type("${");

    expect(await screen.findByRole("listbox", { name: "Vault references" })).toBeInTheDocument();
    expect(screen.getAllByRole("option")).toHaveLength(3);
    expect(screen.getByText("${vault::ecommerce/username}")).toBeInTheDocument();
    expect(screen.getByText("${vault::ecommerce/password}")).toBeInTheDocument();
    expect(screen.getByText("${vault::kafka/password}")).toBeInTheDocument();
    expect(screen.getByRole("combobox", { name: "Password" })).toHaveAttribute("aria-expanded", "true");
  });

  it("narrows the list to what is typed after ${", async () => {
    render(<Field />);

    type("${kaf");

    expect(await screen.findByText("${vault::kafka/password}")).toBeInTheDocument();
    expect(screen.getAllByRole("option")).toHaveLength(1);
  });

  it("writes the reference chosen with the arrow keys and Enter", async () => {
    render(<Field />);
    type("${");
    await screen.findByRole("listbox");
    const input = screen.getByLabelText("Password");

    fireEvent.keyDown(input, { key: "ArrowDown" });
    fireEvent.keyDown(input, { key: "Enter" });

    expect(input).toHaveValue("${vault::ecommerce/password}");
    expect(screen.queryByRole("listbox")).not.toBeInTheDocument();
  });

  it("writes the reference chosen with a click", async () => {
    render(<Field />);
    type("${");

    fireEvent.click(await screen.findByText("${vault::kafka/password}"));

    expect(screen.getByLabelText("Password")).toHaveValue("${vault::kafka/password}");
    expect(screen.queryByRole("listbox")).not.toBeInTheDocument();
  });

  it("completes a reference inside a longer value and keeps the rest", async () => {
    render(<Field />);
    type('password="${ka" user="x"', 14);
    await screen.findByRole("listbox");

    fireEvent.keyDown(screen.getByLabelText("Password"), { key: "Enter" });

    expect(screen.getByLabelText("Password")).toHaveValue(
      'password="${vault::kafka/password}" user="x"'
    );
  });

  it("does not choose a reference after the caret moved", async () => {
    render(<Field />);
    type("abc ${ka");
    await screen.findByRole("listbox");
    const input = screen.getByLabelText("Password") as HTMLInputElement;
    input.setSelectionRange(0, 0);

    fireEvent.keyDown(input, { key: "Enter" });

    expect(input).toHaveValue("abc ${ka");
    expect(screen.queryByRole("listbox")).not.toBeInTheDocument();
  });

  it("gives the chosen reference to a form held by react-hook-form", async () => {
    const onSubmit = vi.fn();
    render(<HookFormField onSubmit={onSubmit} />);
    type("${kaf");
    await screen.findByRole("listbox");

    fireEvent.keyDown(screen.getByLabelText("Password"), { key: "Enter" });
    // Enter chose the reference and did not send the form.
    expect(onSubmit).not.toHaveBeenCalled();
    fireEvent.click(screen.getByRole("button", { name: "Save" }));

    await waitFor(() => expect(onSubmit).toHaveBeenCalled());
    expect(onSubmit.mock.calls[0][0]).toEqual({ password: "${vault::kafka/password}" });
  });

  it("closes the list on Escape and leaves what was typed", async () => {
    render(<Field />);
    type("${");
    await screen.findByRole("listbox");
    const input = screen.getByLabelText("Password");

    fireEvent.keyDown(input, { key: "Escape" });

    expect(screen.queryByRole("listbox")).not.toBeInTheDocument();
    expect(input).toHaveValue("${");
  });

  it("goes to the next field of the form on Tab, and to the one before on Shift+Tab", async () => {
    const user = userEvent.setup();
    render(
      <>
        <input aria-label="Before" />
        <Field />
        <input aria-label="After" />
      </>
    );
    const input = screen.getByLabelText("Password");

    input.focus();
    type("${");
    await screen.findByRole("listbox");
    await user.tab();

    expect(screen.queryByRole("listbox")).not.toBeInTheDocument();
    expect(screen.getByLabelText("After")).toHaveFocus();

    input.focus();
    type("${k");
    await screen.findByRole("listbox");
    await user.tab({ shift: true });

    expect(screen.queryByRole("listbox")).not.toBeInTheDocument();
    expect(screen.getByLabelText("Before")).toHaveFocus();
  });

  it("does not double a closing brace that is already after the caret", async () => {
    render(<Field />);
    const input = screen.getByLabelText("Password");
    type("${kaf}", 5);
    await screen.findByRole("listbox");

    fireEvent.keyDown(input, { key: "Enter" });

    expect(input).toHaveValue("${vault::kafka/password}");
  });

  it("closes the list once the expression is closed by hand", async () => {
    render(<Field />);
    type("${");
    await screen.findByRole("listbox");

    type("${env::HOME}");

    expect(screen.queryByRole("listbox")).not.toBeInTheDocument();
  });

  it("passes the keys on to the form it is in", async () => {
    const onKeyDown = vi.fn();
    render(<Field onKeyDown={onKeyDown} />);

    fireEvent.keyDown(screen.getByLabelText("Password"), { key: "Enter" });

    expect(onKeyDown).toHaveBeenCalledTimes(1);
  });

  it("shows no list while vaults are off, and does not read the catalog", async () => {
    const settingsAsked = vi.fn();
    const vaultsAsked = vi.fn();
    server.use(
      http.get("*/api/vaults/settings", () => {
        settingsAsked();
        return HttpResponse.json({ enabled: false });
      }),
      http.get("*/api/vaults", () => {
        vaultsAsked();
        return HttpResponse.json([]);
      })
    );
    render(<Field />);

    type("${");

    await waitFor(() => expect(settingsAsked).toHaveBeenCalled());
    await new Promise((resolve) => setTimeout(resolve, 50));
    expect(vaultsAsked).not.toHaveBeenCalled();
    expect(screen.queryByRole("listbox")).not.toBeInTheDocument();
    expect(screen.getByRole("textbox", { name: "Password" })).toHaveValue("${");
  });

  it("shows no list to a user who may not read vaults", async () => {
    const settingsAsked = vi.fn();
    server.use(
      http.get("*/api/vaults/settings", () => {
        settingsAsked();
        return HttpResponse.json({ error: "Forbidden" }, { status: 403 });
      })
    );
    render(<Field />);

    type("${");

    await waitFor(() => expect(settingsAsked).toHaveBeenCalled());
    await new Promise((resolve) => setTimeout(resolve, 50));
    expect(screen.queryByRole("listbox")).not.toBeInTheDocument();
  });
});
