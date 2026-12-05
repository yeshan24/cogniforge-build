import { useEffect } from 'react';

export const APP_NAME = 'CogniForge';

/** Sets the browser tab title to "<page> · CogniForge", or just "CogniForge" without a page. */
export function usePageTitle(page?: string): void {
  useEffect(() => {
    document.title = page ? `${page} · ${APP_NAME}` : APP_NAME;
  }, [page]);
}
