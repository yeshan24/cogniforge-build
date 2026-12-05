import { useEffect, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { ApiError } from '../../api/client';
import { formatDate } from '../../api/actions';
import { complianceApi, progressPercent } from '../../api/compliance';
import type { AssessmentSummary, ChecklistItem } from '../../api/compliance';
import { useAuth } from '../../auth/AuthContext';
import { canWriteAssessments } from '../../auth/roles';
import { EditIcon, LinkIcon } from '../../components/Icons';
import PageHeader from '../../components/PageHeader';
import BackLink from '../controls/BackLink';

interface Loaded {
  id: number;
  summary: AssessmentSummary | null;
  items: ChecklistItem[];
  error: string | null;
}

// The server records PASS or FAIL only; FAIL opens a gap and a later PASS resolves it.
const RESULTS: { value: 'PASS' | 'FAIL'; label: string }[] = [
  { value: 'PASS', label: 'Compliant' },
  { value: 'FAIL', label: 'Non-compliant' },
];

export default function AssessmentChecklistPage() {
  const id = Number(useParams().id);
  const { role } = useAuth();
  const canRecord = canWriteAssessments(role);
  const [loaded, setLoaded] = useState<Loaded | null>(null);
  const [saving, setSaving] = useState<number | null>(null);
  const [saveError, setSaveError] = useState<string | null>(null);

  useEffect(() => {
    let cancelled = false;
    Promise.all([complianceApi.assessment(id), complianceApi.checklist(id)])
      .then(([summary, items]) => {
        if (!cancelled) setLoaded({ id, summary, items, error: null });
      })
      .catch((err: unknown) => {
        if (!cancelled) {
          setLoaded({ id, summary: null, items: [], error: err instanceof ApiError ? err.message : 'Could not load assessment.' });
        }
      });
    return () => {
      cancelled = true;
    };
  }, [id]);

  const current = loaded?.id === id ? loaded : null;
  const back = <BackLink to="/compliance" label="Back to Compliance" />;
  if (!current) return <p className="muted">Loading assessment...</p>;
  if (!current.summary) {
    return (
      <>
        {back}
        <div className="error" role="alert">
          {current.error}
        </div>
      </>
    );
  }

  const summary = current.summary;
  const percent = progressPercent(summary);
  const remaining = summary.totalItems - summary.assessedItems;

  async function record(item: ChecklistItem, result: 'PASS' | 'FAIL') {
    if (item.result === result) return;
    setSaving(item.id);
    setSaveError(null);
    try {
      await complianceApi.record(id, item.id, result);
      setLoaded((prev) => {
        if (!prev || !prev.summary) return prev;
        const wasAssessed = item.result !== 'NOT_ASSESSED';
        const failedDelta = (result === 'FAIL' ? 1 : 0) - (item.result === 'FAIL' ? 1 : 0);
        return {
          ...prev,
          items: prev.items.map((i) => (i.id === item.id ? { ...i, result } : i)),
          summary: {
            ...prev.summary,
            assessedItems: prev.summary.assessedItems + (wasAssessed ? 0 : 1),
            failedItems: prev.summary.failedItems + failedDelta,
          },
        };
      });
    } catch (err) {
      setSaveError(err instanceof ApiError ? err.message : 'Could not save the result.');
    } finally {
      setSaving(null);
    }
  }

  return (
    <>
      {back}
      <PageHeader
        title={`Assessment · ${summary.title}`}
        subtitle={`${summary.frameworkName} · started ${formatDate(summary.createdAt)} · by ${summary.createdByName}`}
      />

      <section className="ui-card cmp-progress-card">
        <div>
          <strong>
            {summary.assessedItems} of {summary.totalItems} items completed
          </strong>
          <span className="muted">
            {percent}% · {remaining} remaining{summary.failedItems > 0 && ` · ${summary.failedItems} non-compliant`}
          </span>
        </div>
        <span
          className="ui-progress cmp-progress-wide"
          role="progressbar"
          aria-label="Assessment progress"
          aria-valuenow={percent}
          aria-valuemin={0}
          aria-valuemax={100}
        >
          <span className="ui-progress-bar ui-tone-info" style={{ width: `${percent}%` }} />
        </span>
      </section>

      {!canRecord && <p className="muted">You can view this checklist. Recording results needs an assessor role.</p>}
      {saveError && (
        <div className="error" role="alert">
          {saveError}
        </div>
      )}

      <ul className="ui-card cmp-checklist">
        {current.items.map((item) => (
          <li key={item.id} className="cmp-check">
            <input
              type="checkbox"
              checked={item.result !== 'NOT_ASSESSED'}
              readOnly
              tabIndex={-1}
              aria-label={item.result !== 'NOT_ASSESSED' ? 'Assessed' : 'Not assessed'}
            />
            <div className="cmp-check-text">
              <span className="cmp-check-ref">{item.clauseRef}</span>
              <strong>{item.title}</strong>
            </div>
            <div className="cmp-segment" role="group" aria-label={`Result for ${item.clauseRef}`}>
              {RESULTS.map((r) => (
                <button
                  key={r.value}
                  type="button"
                  className={item.result === r.value ? `active cmp-segment-${r.value.toLowerCase()}` : undefined}
                  aria-pressed={item.result === r.value}
                  disabled={!canRecord || saving === item.id}
                  onClick={() => record(item, r.value)}
                >
                  {r.label}
                </button>
              ))}
            </div>
            <span className="cmp-evidence">
              <LinkIcon size={14} />
              {item.evidenceCount} evidence
            </span>
            <Link
              to={`/compliance/requirements/${item.requirementId}`}
              className="cmp-icon-link"
              aria-label={`Open ${item.clauseRef} details`}
            >
              <EditIcon size={16} />
            </Link>
          </li>
        ))}
      </ul>
    </>
  );
}
