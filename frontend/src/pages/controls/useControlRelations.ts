import { useEffect, useState } from 'react';
import { ApiError } from '../../api/client';
import { controlsApi } from '../../api/controls';
import type { ControlLinks, Evidence, LinkedRequirement } from '../../api/controls';

export interface ControlRelations {
  requirements: LinkedRequirement[];
  links: ControlLinks;
  evidence: Evidence[];
}

interface Result {
  id: number;
  data: ControlRelations | null;
  error: string | null;
}

// Loads what a control is linked to. Used by the library side panel and the detail page.
export function useControlRelations(id: number | null) {
  const [result, setResult] = useState<Result | null>(null);

  useEffect(() => {
    if (id === null) return;
    let cancelled = false;
    Promise.all([controlsApi.requirements(id), controlsApi.links(id), controlsApi.evidence(id)])
      .then(([requirements, links, evidence]) => {
        if (!cancelled) setResult({ id, data: { requirements, links, evidence }, error: null });
      })
      .catch((err: unknown) => {
        if (cancelled) return;
        const message = err instanceof ApiError ? err.message : 'Could not load linked items.';
        setResult({ id, data: null, error: message });
      });
    return () => {
      cancelled = true;
    };
  }, [id]);

  const current = result && result.id === id ? result : null;
  return {
    relations: current?.data ?? null,
    error: current?.error ?? null,
    loading: id !== null && current === null,
  };
}
