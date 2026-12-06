import { useEffect, useId, useRef, useState } from 'react';
import type { KeyboardEvent as ReactKeyboardEvent, ReactNode } from 'react';
import { CheckIcon } from './Icons';

export interface MenuItem {
  key: string;
  label: string;
  /** Shown under the label in smaller text. */
  detail?: string;
  icon?: ReactNode;
  /** For a single-choice menu: makes the item a menuitemradio with this state. */
  checked?: boolean;
  danger?: boolean;
  onSelect: () => void;
}

interface MenuButtonProps {
  /** What the trigger shows. */
  children: ReactNode;
  /** Accessible name of the trigger, e.g. "Framework: ISO/IEC 27001:2022". */
  label: string;
  /** Accessible name of the menu itself. */
  menuLabel: string;
  items: MenuItem[];
  /** Non-interactive content at the top of the menu, e.g. the signed-in user. */
  header?: ReactNode;
  triggerClassName?: string;
  menuClassName?: string;
}

/**
 * A button that opens a custom menu (WAI-ARIA menu button pattern). Enter, Space or the arrow
 * keys open it; arrows, Home and End move between items; Escape closes it and returns focus to
 * the button; Tab or a click outside closes it.
 */
export default function MenuButton({
  children,
  label,
  menuLabel,
  items,
  header,
  triggerClassName,
  menuClassName,
}: MenuButtonProps) {
  const [open, setOpen] = useState(false);
  const [active, setActive] = useState(0);
  const rootRef = useRef<HTMLDivElement>(null);
  const triggerRef = useRef<HTMLButtonElement>(null);
  const itemRefs = useRef<(HTMLButtonElement | null)[]>([]);
  const menuId = useId();

  // Focus follows the active item while the menu is open.
  useEffect(() => {
    if (open) itemRefs.current[active]?.focus();
  }, [open, active]);

  // A click or tap outside closes the menu without moving focus.
  useEffect(() => {
    if (!open) return;
    function onPointer(event: PointerEvent) {
      if (rootRef.current && !rootRef.current.contains(event.target as Node)) setOpen(false);
    }
    document.addEventListener('pointerdown', onPointer);
    return () => document.removeEventListener('pointerdown', onPointer);
  }, [open]);

  function openAt(index: number) {
    if (items.length === 0) return;
    setActive((index + items.length) % items.length);
    setOpen(true);
  }

  function firstIndex() {
    const checked = items.findIndex((item) => item.checked);
    return checked >= 0 ? checked : 0;
  }

  function close(returnFocus: boolean) {
    setOpen(false);
    if (returnFocus) triggerRef.current?.focus();
  }

  function onTriggerKey(event: ReactKeyboardEvent<HTMLButtonElement>) {
    if (event.key === 'ArrowDown' || event.key === 'Enter' || event.key === ' ') {
      event.preventDefault();
      openAt(firstIndex());
    } else if (event.key === 'ArrowUp') {
      event.preventDefault();
      openAt(items.length - 1);
    }
  }

  function onMenuKey(event: ReactKeyboardEvent<HTMLDivElement>) {
    switch (event.key) {
      case 'ArrowDown':
        event.preventDefault();
        setActive((i) => (i + 1) % items.length);
        break;
      case 'ArrowUp':
        event.preventDefault();
        setActive((i) => (i - 1 + items.length) % items.length);
        break;
      case 'Home':
        event.preventDefault();
        setActive(0);
        break;
      case 'End':
        event.preventDefault();
        setActive(items.length - 1);
        break;
      case 'Escape':
        event.preventDefault();
        event.stopPropagation();
        close(true);
        break;
      case 'Tab':
        close(false);
        break;
      default: {
        // Typing a letter jumps to the next item that starts with it.
        if (event.key.length === 1 && /\S/.test(event.key)) {
          const key = event.key.toLowerCase();
          const next = items.findIndex(
            (item, i) => i > active && item.label.toLowerCase().startsWith(key),
          );
          const wrapped = next >= 0 ? next : items.findIndex((item) => item.label.toLowerCase().startsWith(key));
          if (wrapped >= 0) setActive(wrapped);
        }
      }
    }
  }

  function select(item: MenuItem) {
    close(true);
    item.onSelect();
  }

  return (
    <div className="ui-menu" ref={rootRef}>
      <button
        ref={triggerRef}
        type="button"
        className={triggerClassName}
        aria-label={label}
        aria-haspopup="menu"
        aria-expanded={open}
        aria-controls={open ? menuId : undefined}
        onClick={() => (open ? close(false) : openAt(firstIndex()))}
        onKeyDown={onTriggerKey}
      >
        {children}
      </button>
      {open && (
        <div
          id={menuId}
          className={menuClassName ? `ui-menu-pop ${menuClassName}` : 'ui-menu-pop'}
          role="menu"
          aria-label={menuLabel}
          onKeyDown={onMenuKey}
        >
          {header && <div className="ui-menu-header">{header}</div>}
          {items.map((item, index) => {
            const radio = item.checked !== undefined;
            return (
              <button
                key={item.key}
                ref={(el) => {
                  itemRefs.current[index] = el;
                }}
                type="button"
                role={radio ? 'menuitemradio' : 'menuitem'}
                aria-checked={radio ? item.checked : undefined}
                tabIndex={index === active ? 0 : -1}
                className={[
                  'ui-menu-item',
                  item.checked && 'ui-menu-item-checked',
                  item.danger && 'ui-menu-item-danger',
                ]
                  .filter(Boolean)
                  .join(' ')}
                onClick={() => select(item)}
                onMouseEnter={() => setActive(index)}
              >
                {item.icon && <span className="ui-menu-icon" aria-hidden="true">{item.icon}</span>}
                <span className="ui-menu-text">
                  <span className="ui-menu-label">{item.label}</span>
                  {item.detail && <span className="ui-menu-detail">{item.detail}</span>}
                </span>
                {radio && (
                  <span className="ui-menu-check" aria-hidden="true">
                    {item.checked && <CheckIcon size={14} />}
                  </span>
                )}
              </button>
            );
          })}
        </div>
      )}
    </div>
  );
}
