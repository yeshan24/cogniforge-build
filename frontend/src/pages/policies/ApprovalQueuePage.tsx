import { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { ApiError } from '../../api/client';
import { POLICY_STATUS_LABELS, POLICY_STATUS_TONES, policiesApi, versionLabel } from '../../api/policies';
import type { QueueItem, QueueView, ReviewDecision } from '../../api/policies';
import { useAuth } from '../../auth/AuthContext';
import { canReviewPolicies } from '../../auth/roles';
import Button from '../../components/Button';
import DataTable from '../../components/DataTable';
import type { Column } from '../../components/DataTable';
import { CheckIcon } from '../../components/Icons';
import PageHeader from '../../components/PageHeader';
import StatusBadge from '../../components/StatusBadge';
import BackLink from '../controls/BackLink';

interface Loaded {
  view: QueueView;
  items: QueueItem[];
  error: string | null;
}

// The change note is one field; show each line or sentence as its own item, as in the design.
function changesOf(note: string): string[] {
  return note
    .split(/\r?\n|;\s*|\.\s+/)
    .map((s) => s.trim().replace(/\.$/, ''))
    .filter(Boolean);
}

async function fetchView(view: QueueView): Promise<Loaded> {
  try {
    return { view, items: await policiesApi.queue(view), error: null };
  } catch (err) {
    return { view, items: [], error: err instanceof ApiError ? err.message : 'Could not load the queue.' };
  }
}

const days = (n: number) => `${n} day${n === 1 ? '' : 's'}`;

export default function ApprovalQueuePage() {
  const { role } = useAuth();
  const reviewer = canReviewPolicies(role);
  const [view, setView] = useState<QueueView>('pending');
  const [loaded, setLoaded] = useState<Loaded | null>(null);
  const [pendingCount, setPendingCount] = useState<number | null>(null);
  const [selectedId, setSelectedId] = useState<number | null>(null);
  const [comment, setComment] = useState('');
  const [busy, setBusy] = useState(false);
  const [reviewError, setReviewError] = useState<string | null>(null);

  useEffect(() => {
    let cancelled = false;
    fetchView(view).then((result) => {
      if (cancelled) return;
      setLoaded(result);
      if (view === 'pending' && !result.error) setPendingCount(result.items.length);
    });
    return () => {
      cancelled = true;
    };
  }, [view]);

  // The pending count shows on its tab whichever tab is open.
  useEffect(() => {
    let cancelled = false;
    policiesApi
      .queue('pending')
      .then((items) => {
        if (!cancelled) setPendingCount(items.length);
      })
      .catch(() => {});
    return () => {
      cancelled = true;
    };
  }, []);

  const current = loaded?.view === view ? loaded : null;
  const items = current?.items ?? [];
  const selected = items.find((i) => i.versionId === selectedId) ?? items[0] ?? null;

  function choose(item: QueueItem) {
    setSelectedId(item.versionId);
    setComment('');
    setReviewError(null);
  }

  async function review(decision: ReviewDecision) {
    if (!selected) return;
    if (decision === 'REQUEST_CHANGES' && !comment.trim()) {
      setReviewError('Add a comment so the author knows what to change.');
      return;
    }
    setBusy(true);
    setReviewError(null);
    try {
      await policiesApi.review(selected.versionId, decision, comment.trim() || null);
      setComment('');
      setSelectedId(null);
      const [result, pending] = await Promise.all([fetchView(view), policiesApi.queue('pending')]);
      setLoaded(result);
      setPendingCount(pending.length);
    } catch (err) {
      setReviewError(err instanceof ApiError ? err.message : 'Could not save the review.');
    } finally {
      setBusy(false);
    }
  }

  const tabs: [QueueView, string][] = [
    ['pending', `Pending${pendingCount !== null ? ` ${pendingCount}` : ''}`],
    ...(reviewer ? ([['approved', 'Approved by me']] as [QueueView, string][]) : []),
    ['rejected', 'Changes requested'],
  ];

  const columns: Column<QueueItem>[] = [
    { key: 'title', header: 'Document', render: (i) => <span className="pol-title">{i.title}</span> },
    { key: 'version', header: 'Ver.', render: (i) => versionLabel(i.version) },
    { key: 'by', header: 'Submitted by', render: (i) => i.submittedBy },
    view === 'pending'
      ? { key: 'waiting', header: 'Waiting', render: (i) => days(i.waitingDays) }
      : {
          key: 'status',
          header: 'Status',
          render: (i) => <StatusBadge tone={POLICY_STATUS_TONES[i.status]}>{POLICY_STATUS_LABELS[i.status]}</StatusBadge>,
        },
  ];

  return (
    <>
      <BackLink to="/policies" label="Back to Policies & Docs" />
      <PageHeader
        title="Approval Queue"
        subtitle={reviewer ? 'Documents waiting for your review' : 'Documents waiting for review'}
      />

      <div className="ctl-toolbar">
        <div className="ctl-chips" role="group" aria-label="Queue view">
          {tabs.map(([value, label]) => (
            <button
              key={value}
              type="button"
              className={view === value ? 'ctl-chip active' : 'ctl-chip'}
              aria-pressed={view === value}
              onClick={() => {
                setView(value);
                setSelectedId(null);
                setReviewError(null);
              }}
            >
              {label}
            </button>
          ))}
        </div>
      </div>

      <div className={selected ? 'ctl-layout ctl-layout-panel' : 'ctl-layout'}>
        <DataTable
          columns={columns}
          rows={items}
          rowKey={(i) => String(i.versionId)}
          loading={!current}
          error={current?.error}
          emptyText={view === 'pending' ? 'Nothing is waiting for review.' : 'Nothing here yet.'}
          onRowClick={choose}
          isRowSelected={(i) => i.versionId === selected?.versionId}
        />

        {selected && (
          <aside className="ui-card ctl-panel">
            <span className="ctl-links-title">{view === 'pending' ? 'Reviewing' : 'Reviewed'}</span>
            <h2 className="ctl-panel-title">
              {selected.title} {versionLabel(selected.version)}
            </h2>
            <Link to={`/policies/${selected.policyId}`} className="ctl-panel-code">
              Open document
            </Link>
            <div>
              <h3 className="pol-panel-heading">Changes in this version</h3>
              <ul className="pol-changes">
                {changesOf(selected.changeNote).map((c) => (
                  <li key={c}>
                    <CheckIcon size={14} />
                    {c}
                  </li>
                ))}
              </ul>
            </div>

            {view !== 'pending' && (
              <div className="ctl-divider-top">
                <h3 className="pol-panel-heading">Reviewer</h3>
                <p className="ctl-description">{selected.reviewer ?? '—'}</p>
                {selected.reviewComment && <p className="pol-review-note">{selected.reviewComment}</p>}
              </div>
            )}

            {view === 'pending' && reviewer && (
              <div className="ctl-divider-top">
                {reviewError && (
                  <div className="error" role="alert">
                    {reviewError}
                  </div>
                )}
                <label className="pol-panel-heading" htmlFor="review-comment">
                  Reviewer comment
                </label>
                <textarea
                  id="review-comment"
                  className="pol-comment"
                  rows={3}
                  maxLength={500}
                  placeholder="Add a comment..."
                  value={comment}
                  onChange={(e) => setComment(e.target.value)}
                />
                <div className="pol-review-actions">
                  <Button icon={<CheckIcon size={16} />} disabled={busy} onClick={() => review('APPROVE')}>
                    Approve
                  </Button>
                  <Button variant="outline" disabled={busy} onClick={() => review('REQUEST_CHANGES')}>
                    Request changes
                  </Button>
                </div>
              </div>
            )}
          </aside>
        )}
      </div>
    </>
  );
}
