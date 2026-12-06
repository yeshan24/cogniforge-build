import { useEffect, useRef } from 'react';

/** Focus and visibilitychange usually fire together; calls closer than this count as one. */
const MIN_GAP_MS = 2000;

/**
 * Calls `callback` every `intervalMs` while the tab is visible, and once more whenever the tab
 * becomes visible or the window regains focus. Nothing runs while the tab is hidden.
 * The first call is the caller's job (e.g. the initial load).
 */
export function useVisiblePolling(callback: () => void, intervalMs: number, enabled = true): void {
  const latest = useRef(callback);
  useEffect(() => {
    latest.current = callback;
  }, [callback]);

  useEffect(() => {
    if (!enabled) return;
    let timer: number | undefined;
    let lastRun = Date.now();

    function run() {
      if (Date.now() - lastRun < MIN_GAP_MS) return;
      lastRun = Date.now();
      latest.current();
    }
    function stop() {
      if (timer !== undefined) window.clearInterval(timer);
      timer = undefined;
    }
    function start() {
      stop();
      if (document.visibilityState === 'visible') timer = window.setInterval(run, intervalMs);
    }
    function onVisibility() {
      if (document.visibilityState === 'visible') {
        run();
        start();
      } else {
        stop();
      }
    }
    function onFocus() {
      run();
      start();
    }

    start();
    document.addEventListener('visibilitychange', onVisibility);
    window.addEventListener('focus', onFocus);
    return () => {
      stop();
      document.removeEventListener('visibilitychange', onVisibility);
      window.removeEventListener('focus', onFocus);
    };
  }, [enabled, intervalMs]);
}
