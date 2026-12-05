import { useEffect, useMemo, useState } from 'react';
import { ApiError } from '../../api/client';
import type { Requirement } from '../../api/client';
import { controlsApi } from '../../api/controls';
import type { Control } from '../../api/controls';
import { useAuth } from '../../auth/AuthContext';
import { canWriteControls } from '../../auth/roles';
import Button from '../../components/Button';
import { CheckIcon } from '../../components/Icons';
import PageHeader from '../../components/PageHeader';
import StatusBadge from '../../components/StatusBadge';
import BackLink from './BackLink';

const key = (controlId: number, requirementId: number) => `${controlId}:${requirementId}`;

export default function MappingMatrixPage() {
  const { role } = useAuth();
  const canEdit = canWriteControls(role);
  const [controls, setControls] = useState<Control[]>([]);
  const [requirements, setRequirements] = useState<Requirement[]>([]);
  const [saved, setSaved] = useState<Set<string>>(new Set());
  const [draft, setDraft] = useState<Set<string>>(new Set());
  const [extraColumns, setExtraColumns] = useState<number[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [saving, setSaving] = useState(false);
  const [notice, setNotice] = useState<string | null>(null);

  useEffect(() => {
    let cancelled = false;
    Promise.all([controlsApi.list(), controlsApi.frameworkRequirements(), controlsApi.mappings()])
      .then(([c, r, m]) => {
        if (cancelled) return;
        const pairs = new Set(m.map((cell) => key(cell.controlId, cell.requirementId)));
        setControls(c);
        setRequirements(r);
        setSaved(pairs);
        setDraft(new Set(pairs));
      })
      .catch((err: unknown) => {
        if (!cancelled) setError(err instanceof ApiError ? err.message : 'Could not load the mapping.');
      })
      .finally(() => {
        if (!cancelled) setLoading(false);
      });
    return () => {
      cancelled = true;
    };
  }, []);

  // Columns: every requirement mapped at least once (saved or in the draft), plus ones added by hand.
  const columns = useMemo(() => {
    const used = new Set(extraColumns);
    for (const pair of [...saved, ...draft]) used.add(Number(pair.split(':')[1]));
    return requirements.filter((r) => used.has(r.id));
  }, [requirements, saved, draft, extraColumns]);

  const addable = requirements.filter((r) => !columns.some((c) => c.id === r.id));

  const changedControls = useMemo(() => {
    const changed = new Set<number>();
    for (const pair of saved) if (!draft.has(pair)) changed.add(Number(pair.split(':')[0]));
    for (const pair of draft) if (!saved.has(pair)) changed.add(Number(pair.split(':')[0]));
    return [...changed];
  }, [saved, draft]);

  function toggle(controlId: number, requirementId: number) {
    setNotice(null);
    setDraft((current) => {
      const next = new Set(current);
      const k = key(controlId, requirementId);
      if (next.has(k)) next.delete(k);
      else next.add(k);
      return next;
    });
  }

  async function save() {
    setSaving(true);
    setError(null);
    setNotice(null);
    try {
      // One PUT per changed control: the server replaces that control's whole mapping.
      for (const controlId of changedControls) {
        const ids = requirements.filter((r) => draft.has(key(controlId, r.id))).map((r) => r.id);
        await controlsApi.setRequirements(controlId, ids);
      }
      setSaved(new Set(draft));
      setNotice(`Saved mapping for ${changedControls.length} control${changedControls.length === 1 ? '' : 's'}.`);
    } catch (err) {
      setError(err instanceof ApiError ? err.message : 'Could not save the mapping.');
    } finally {
      setSaving(false);
    }
  }

  return (
    <>
      <BackLink />
      <PageHeader
        title="Control ↔ Requirement Mapping"
        subtitle={canEdit ? 'Click a cell to map or unmap a control to a requirement' : 'Which controls satisfy each requirement'}
        actions={
          canEdit && (
            <Button icon={<CheckIcon size={16} />} onClick={save} disabled={saving || changedControls.length === 0}>
              {saving ? 'Saving...' : 'Save mapping'}
            </Button>
          )
        }
      />

      {error && (
        <div className="error" role="alert">
          {error}
        </div>
      )}
      {notice && (
        <div className="success" role="status">
          {notice}
        </div>
      )}

      {loading ? (
        <p className="muted">Loading mapping...</p>
      ) : controls.length === 0 ? (
        <p className="muted">No controls yet.</p>
      ) : (
        <>
          {canEdit && addable.length > 0 && (
            <div className="ctl-toolbar">
              <select
                className="ctl-select"
                aria-label="Add a requirement column"
                value=""
                onChange={(e) => setExtraColumns((cols) => [...cols, Number(e.target.value)])}
              >
                <option value="">+ Add requirement column</option>
                {addable.map((r) => (
                  <option key={r.id} value={r.id}>
                    {r.clauseRef} {r.title}
                  </option>
                ))}
              </select>
            </div>
          )}
          {columns.length === 0 ? (
            <p className="muted">No requirements are mapped yet.{canEdit && ' Add a requirement column to start.'}</p>
          ) : (
            <div className="ui-card ui-table-wrap ctl-matrix-wrap">
              <table className="ui-table ctl-matrix">
                <thead>
                  <tr>
                    <th>Control</th>
                    {columns.map((r) => (
                      <th key={r.id} title={r.title}>
                        {r.clauseRef}
                      </th>
                    ))}
                  </tr>
                </thead>
                <tbody>
                  {controls.map((c) => (
                    <tr key={c.id}>
                      <td>
                        <span className="ctl-matrix-name">{c.name}</span>
                        <span className="ctl-matrix-code">{c.code}</span>
                      </td>
                      {columns.map((r) => {
                        const on = draft.has(key(c.id, r.id));
                        return (
                          <td key={r.id}>
                            <button
                              type="button"
                              className={on ? 'ctl-cell on' : 'ctl-cell'}
                              aria-pressed={on}
                              aria-label={`${c.code} ${on ? 'maps to' : 'does not map to'} ${r.clauseRef}`}
                              disabled={!canEdit || saving}
                              onClick={() => toggle(c.id, r.id)}
                            >
                              {on && <CheckIcon size={15} />}
                            </button>
                          </td>
                        );
                      })}
                    </tr>
                  ))}
                </tbody>
                <tfoot>
                  <tr>
                    <td>Coverage</td>
                    {columns.map((r) => {
                      const n = controls.filter((c) => draft.has(key(c.id, r.id))).length;
                      return (
                        <td key={r.id}>
                          <StatusBadge tone={n >= 2 ? 'success' : n === 1 ? 'warning' : 'danger'}>{n} ctl</StatusBadge>
                        </td>
                      );
                    })}
                  </tr>
                </tfoot>
              </table>
            </div>
          )}
        </>
      )}
    </>
  );
}
