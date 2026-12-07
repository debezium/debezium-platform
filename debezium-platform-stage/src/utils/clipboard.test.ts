import { afterEach, describe, expect, it, vi } from "vitest";
import { copyToClipboard } from "./clipboard";

const stubFallbackClipboard = (execCommand: () => boolean) => {
  const textArea = {
    value: "",
    style: { position: "", left: "" },
    select: vi.fn(),
    remove: vi.fn(),
  };

  vi.stubGlobal("navigator", { clipboard: undefined });
  vi.stubGlobal("document", {
    createElement: vi.fn(() => textArea),
    body: { appendChild: vi.fn() },
    execCommand,
  });

  return textArea;
};

describe("copyToClipboard", () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it("returns true when the fallback copy succeeds", async () => {
    const textArea = stubFallbackClipboard(() => true);

    await expect(copyToClipboard("CREATE TABLE signal")).resolves.toBe(true);
    expect(textArea.value).toBe("CREATE TABLE signal");
    expect(textArea.select).toHaveBeenCalledOnce();
    expect(textArea.remove).toHaveBeenCalledOnce();
  });

  it("returns false when document.execCommand returns false", async () => {
    stubFallbackClipboard(() => false);

    await expect(copyToClipboard("CREATE TABLE signal")).resolves.toBe(false);
  });

  it("returns false when document.execCommand throws", async () => {
    stubFallbackClipboard(() => {
      throw new Error("copy failed");
    });

    await expect(copyToClipboard("CREATE TABLE signal")).resolves.toBe(false);
  });
});
