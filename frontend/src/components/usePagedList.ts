import { useCallback, useEffect, useState } from 'react';
import type { Dispatch, SetStateAction } from 'react';
import { ApiError, PAGE_SIZE } from '../api/client';
import type { Page } from '../api/client';

export interface PagedList<T> {
  rows: T[];
  /** For local updates after a change, e.g. a row the server returned. */
  setRows: Dispatch<SetStateAction<T[]>>;
  loading: boolean;
  error: string | null;
  /** True when the last page was full, so there may be more rows on the server. */
  hasMore: boolean;
  loadingMore: boolean;
  loadMore: () => void;
  reload: () => void;
}

/**
 * Loads a list page by page through the api helpers. The first page loads on mount and again
 * whenever `key` changes (e.g. a "mine only" switch); loadMore appends the next page.
 */
export function usePagedList<T>(
  fetchPage: (page: Page) => Promise<T[]>,
  errorText: string,
  key: unknown = null,
): PagedList<T> {
  const [state, setState] = useState<{ key: unknown; rows: T[]; error: string | null; hasMore: boolean } | null>(null);
  const [loadingMore, setLoadingMore] = useState(false);
  const [version, setVersion] = useState(0);

  const message = useCallback(
    (err: unknown) => (err instanceof ApiError && err.message ? err.message : errorText),
    [errorText],
  );

  useEffect(() => {
    let cancelled = false;
    fetchPage({ limit: PAGE_SIZE, offset: 0 })
      .then((rows) => {
        if (!cancelled) setState({ key, rows, error: null, hasMore: rows.length === PAGE_SIZE });
      })
      .catch((err: unknown) => {
        if (!cancelled) setState({ key, rows: [], error: message(err), hasMore: false });
      });
    return () => {
      cancelled = true;
    };
    // fetchPage is usually an inline arrow; `key` and `version` say when to fetch again.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [key, version, message]);

  const current = state && state.key === key ? state : null;

  const loadMore = useCallback(() => {
    if (!current || loadingMore) return;
    setLoadingMore(true);
    fetchPage({ limit: PAGE_SIZE, offset: current.rows.length })
      .then((more) =>
        setState((prev) => prev && { ...prev, rows: [...prev.rows, ...more], hasMore: more.length === PAGE_SIZE }),
      )
      .catch((err: unknown) => setState((prev) => prev && { ...prev, error: message(err) }))
      .finally(() => setLoadingMore(false));
  }, [current, loadingMore, fetchPage, message]);

  const setRows = useCallback<Dispatch<SetStateAction<T[]>>>((update) => {
    setState((prev) => prev && { ...prev, rows: typeof update === 'function' ? (update as (r: T[]) => T[])(prev.rows) : update });
  }, []);

  return {
    rows: current?.rows ?? [],
    setRows,
    loading: current === null,
    error: current?.error ?? null,
    hasMore: current?.hasMore ?? false,
    loadingMore,
    loadMore,
    reload: useCallback(() => setVersion((v) => v + 1), []),
  };
}
