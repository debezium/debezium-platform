export const copyToClipboard = async (text: string): Promise<boolean> => {
  if (navigator.clipboard?.writeText) {
    try {
      await navigator.clipboard.writeText(text);
      return true;
    } catch {
      return copyTextWithExecCommand(text);
    }
  }

  return copyTextWithExecCommand(text);
};

const copyTextWithExecCommand = (text: string): boolean => {
  let textArea: HTMLTextAreaElement | undefined;

  try {
    textArea = document.createElement("textarea");
    textArea.value = text;
    textArea.style.position = "fixed";
    textArea.style.left = "-9999px";
    document.body.appendChild(textArea);
    textArea.select();
    return document.execCommand("copy");
  } catch {
    return false;
  } finally {
    textArea?.remove();
  }
};
