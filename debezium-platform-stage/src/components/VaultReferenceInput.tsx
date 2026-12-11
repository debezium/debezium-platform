import {
  Menu,
  MenuContent,
  MenuItem,
  MenuList,
  TextInput,
  type TextInputProps,
} from "@patternfly/react-core";
import React, { useId, useMemo, useRef, useState } from "react";
import { flushSync } from "react-dom";
import { useTranslation } from "react-i18next";
import { useVaultReferences } from "../hooks/useVaultReferences";
import {
  completeReference,
  matchesTypedReference,
  openReferenceAt,
  type VaultReferenceOption,
} from "../utils/vaultReference";
import "./VaultReferenceInput.css";

type OpenReference = { start: number; typed: string };

/**
 * A text field for a configuration value. It is a PatternFly `TextInput` and takes the same
 * properties. One thing is added: typing `${` lists the keys of the registered vaults, and
 * choosing one writes the reference (`${vault::<name>/<key>}`) in place of what was typed.
 * A reference can be completed inside a longer value, and typed or pasted without the list.
 */
const VaultReferenceInput = React.forwardRef<HTMLInputElement, TextInputProps>(
  ({ onChange, onKeyDown, onBlur, ...props }, ref) => {
    const { t } = useTranslation();
    const listId = useId();
    const inputRef = useRef<HTMLInputElement | null>(null);

    // The catalog is asked the first time "${" is typed in this field, and kept after that.
    const [wanted, setWanted] = useState(false);
    const [open, setOpen] = useState<OpenReference | undefined>();
    const [activeIndex, setActiveIndex] = useState(0);

    const references = useVaultReferences(wanted);
    const suggestions = useMemo(
      () => (open ? references.filter((option) => matchesTypedReference(option, open.typed)) : []),
      [open, references]
    );
    const isListShown = suggestions.length > 0;
    const active = Math.min(activeIndex, suggestions.length - 1);
    const optionId = (index: number) => `${listId}-option-${index}`;

    const setRefs = (node: HTMLInputElement | null) => {
      inputRef.current = node;
      if (typeof ref === "function") {
        ref(node);
      } else if (ref) {
        ref.current = node;
      }
    };

    const choose = (option: VaultReferenceOption) => {
      const input = inputRef.current;
      if (!input || !open) {
        return;
      }
      const caret = input.selectionStart ?? input.value.length;
      const current = openReferenceAt(input.value, caret);
      if (!current || current.start !== open.start || current.typed !== open.typed) {
        setOpen(undefined);
        return;
      }
      const completed = completeReference(input.value, current.start, caret, option.reference);

      // The form that owns this field listens to its change event, each in its own way. Setting
      // the value on the element and sending that event tells every one of them the same way a
      // key press does. React tracks the value it wrote, so the element's own setter is used.
      const setValue = Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, "value")?.set;
      setValue?.call(input, completed.value);
      input.dispatchEvent(new Event("input", { bubbles: true }));

      input.setSelectionRange(completed.caret, completed.caret);
      setOpen(undefined);
    };

    const handleChange = (event: React.FormEvent<HTMLInputElement>, value: string) => {
      onChange?.(event, value);
      const input = event.currentTarget;
      const found = openReferenceAt(value, input.selectionStart ?? value.length);
      if (found) {
        setWanted(true);
      }
      setOpen(found);
      setActiveIndex(0);
    };

    const handleKeyDown = (event: React.KeyboardEvent<HTMLInputElement>) => {
      if (isListShown) {
        if (event.key === "ArrowDown" || event.key === "ArrowUp") {
          event.preventDefault();
          const step = event.key === "ArrowDown" ? 1 : -1;
          setActiveIndex((active + step + suggestions.length) % suggestions.length);
        } else if (event.key === "Enter") {
          // Enter chooses the reference; it must not send the form.
          event.preventDefault();
          choose(suggestions[active]);
        } else if (event.key === "Escape") {
          event.stopPropagation();
          setOpen(undefined);
        } else if (event.key === "Tab") {
          // The first line of a PatternFly menu is a tab stop. The list is taken away before
          // the browser moves the focus, so that Tab and Shift+Tab go to the fields of the form.
          flushSync(() => setOpen(undefined));
        }
      }
      onKeyDown?.(event);
    };

    const handleBlur = (event: React.FocusEvent<HTMLInputElement>) => {
      setOpen(undefined);
      onBlur?.(event);
    };

    return (
      <div className="vault-reference-input">
        <TextInput
          {...props}
          ref={setRefs}
          onChange={handleChange}
          onKeyDown={handleKeyDown}
          onBlur={handleBlur}
          {...(isListShown && {
            role: "combobox",
            "aria-autocomplete": "list" as const,
            "aria-expanded": true,
            "aria-controls": listId,
            "aria-activedescendant": optionId(active),
          })}
        />
        {isListShown && (
          <Menu
            role="listbox"
            className="vault-reference-input__menu"
            // A press on the list must not take the focus from the field, or the list would close.
            onMouseDown={(event) => event.preventDefault()}
          >
            <MenuContent>
              <MenuList id={listId} aria-label={t("vault:completion.label")}>
                {suggestions.map((option, index) => (
                  <MenuItem
                    key={option.reference}
                    id={optionId(index)}
                    itemId={option.reference}
                    isFocused={index === active}
                    onClick={() => choose(option)}
                  >
                    {option.reference}
                  </MenuItem>
                ))}
              </MenuList>
            </MenuContent>
          </Menu>
        )}
      </div>
    );
  }
);

VaultReferenceInput.displayName = "VaultReferenceInput";

export default VaultReferenceInput;
