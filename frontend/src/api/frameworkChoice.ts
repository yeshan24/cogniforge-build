import { useEffect, useState, useSyncExternalStore } from 'react';
import { complianceApi } from './compliance';
import type { Framework } from './client';

// The framework the user is looking at, shared by the header badge, Compliance, Dashboard and Reports,
// and kept across visits in this browser.
const KEY = 'cogniforge.framework';
const CHOSEN = 'cogniforge:framework-chosen';
const CHANGED = 'cogniforge:frameworks-changed';

function read(): string | null {
  try {
    return localStorage.getItem(KEY);
  } catch {
    return null;
  }
}

function subscribe(callback: () => void): () => void {
  window.addEventListener(CHOSEN, callback);
  window.addEventListener('storage', callback);
  return () => {
    window.removeEventListener(CHOSEN, callback);
    window.removeEventListener('storage', callback);
  };
}

export function chooseFramework(code: string): void {
  try {
    localStorage.setItem(KEY, code);
  } catch {
    // Storage can be off (private mode); the choice then lasts until the page reloads.
  }
  window.dispatchEvent(new Event(CHOSEN));
}

/** The stored choice, which may name a framework that no longer exists: pass it to pickFramework. */
export function useChosenFramework(): string | null {
  return useSyncExternalStore(subscribe, read, () => null);
}

/** The chosen framework if it is in the list, otherwise the first one. */
export function pickFramework(list: { code: string }[] | null | undefined, chosen: string | null): string | null {
  if (!list || list.length === 0) return null;
  return list.find((f) => f.code === chosen)?.code ?? list[0].code;
}

/** Tells every open framework list (e.g. the header badge) to reload after a create, edit or archive. */
export function notifyFrameworksChanged(): void {
  window.dispatchEvent(new Event(CHANGED));
}

/** Active frameworks, reloaded whenever notifyFrameworksChanged is called. */
export function useActiveFrameworks(): { frameworks: Framework[] | null; error: string | null } {
  const [state, setState] = useState<{ frameworks: Framework[] | null; error: string | null }>({
    frameworks: null,
    error: null,
  });
  useEffect(() => {
    let cancelled = false;
    function load() {
      complianceApi.frameworks().then(
        (frameworks) => !cancelled && setState({ frameworks, error: null }),
        () => !cancelled && setState((s) => ({ frameworks: s.frameworks, error: 'Could not load frameworks.' })),
      );
    }
    load();
    window.addEventListener(CHANGED, load);
    return () => {
      cancelled = true;
      window.removeEventListener(CHANGED, load);
    };
  }, []);
  return state;
}
