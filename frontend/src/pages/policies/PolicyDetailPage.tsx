import { useCallback, useEffect, useState } from 'react';
import { Link, useNavigate, useParams } from 'react-router-dom';
import { ApiError } from '../../api/client';
import { formatDate } from '../../api/actions';
import { initialsOf } from '../../api/controls';
import {
  POLICY_STATUS_LABELS,
  POLICY_STATUS_TONES,
  daysUntil,
  policiesApi,
  versionLabel,
} from '../../api/policies';
import type { PolicyDetail, PolicyStatus, PolicyVersion } from '../../api/policies';
import { useAuth } from '../../auth/AuthContext';
import { canReviewPolicies, canWritePolicies } from '../../auth/roles';
import Button from '../../components/Button';
import DataTable from '../../components/DataTable';
import type { Column } from '../../components/DataTable';
import { CheckIcon, ClockIcon, FileIcon, SendIcon, UploadIcon } from '../../components/Icons';
import PageHeader from '../../components/PageHeader';
import StatusBadge from '../../components/StatusBadge';
import BackLink from '../controls/BackLink';

const STEPS = ['Draft', 'In review', 'Approved', 'Published'];
const LIVE: PolicyStatus[] = ['APPROVED', 'PUBLISHED', 'EXPIRING', 'EXPIRED'];
const OPEN: PolicyStatus[] = ['DRAFT', 'IN_REVIEW', 'CHANGES_REQUESTED'];

// Where the latest version sits in the workflow. Expiring and expired versions are live (published).
function stepOf(status: PolicyStatus): number {
  switch (status) {
    case 'IN_REVIEW':
      return 1;
    case 'APPROVED':
      return 2;
    case 'PUBLISHED':
    case 'EXPIRING':
    case 'EXPIRED':
    case 'SUPERSEDED':
      return 3;
    default:
      return 0;
  }
}

interface Loaded {
  id: number;
  policy: PolicyDetail | null;
  error: string | null;
}

export default function PolicyDetailPage() {
  const { id: idParam } = useParams();
  const id = Number(idParam);
  const { role } = useAuth();
  const navigate = useNavigate();
  const [loaded, setLoaded] = useState<Loaded | null>(null);
  const [busy, setBusy] = useState(false);
  const [actionError, setActionError] = useState<string | null>(null);

  const load = useCallback(
    () =>
      policiesApi
        .get(id)
        .then((policy) => setLoaded({ id, policy, error: null }))
        .catch((err: unknown) =>
          setLoaded({ id, policy: null, error: err instanceof ApiError ? err.message : 'Could not load the policy.' }),
        ),
    [id],
  );

  useEffect(() => {
    let cancelled = false;
    policiesApi
      .get(id)
      .then((policy) => {
        if (!cancelled) setLoaded({ id, policy, error: null });
      })
      .catch((err: unknown) => {
        if (!cancelled) {
          setLoaded({ id, policy: null, error: err instanceof ApiError ? err.message : 'Could not load the policy.' });
        }
      });
    return () => {
      cancelled = true;
    };
  }, [id]);

  async function run(action: () => Promise<void>) {
    setBusy(true);
    setActionError(null);
    try {
      await action();
      await load();
    } catch (err) {
      setActionError(err instanceof ApiError ? err.message : 'The action failed.');
    } finally {
      setBusy(false);
    }
  }

  const back = <BackLink to="/policies" label="Back to Policies & Docs" />;
  const current = loaded?.id === id ? loaded : null;
  if (!current) return <p className="muted">Loading policy...</p>;
  if (current.error || !current.policy) {
    return (
      <>
        {back}
        <div className="error" role="alert">
          {current.error ?? 'Policy not found.'}
        </div>
      </>
    );
  }

  const p = current.policy;
  const latest: PolicyVersion | undefined = p.versions[0];
  const live = p.versions.find((v) => LIVE.includes(v.status));
  const shown = live ?? latest;
  const step = latest ? stepOf(latest.status) : 0;
  const writer = canWritePolicies(role);
  const reviewer = canReviewPolicies(role);
  const daysLeft = live ? daysUntil(live.expiryDate) : null;

  const columns: Column<PolicyVersion>[] = [
    { key: 'version', header: 'Version', render: (v) => <strong>{versionLabel(v.version)}</strong> },
    { key: 'date', header: 'Effective', render: (v) => formatDate(v.effectiveDate) },
    { key: 'author', header: 'Author', render: (v) => v.author },
    {
      key: 'note',
      header: 'Change note',
      render: (v) => (
        <>
          {v.changeNote}
          {v.reviewComment && <span className="pol-review-note">Reviewer: {v.reviewComment}</span>}
        </>
      ),
    },
    {
      key: 'review',
      header: 'Reviewed',
      render: (v) => (v.reviewer ? `${v.reviewer}${v.reviewedAt ? ` · ${formatDate(v.reviewedAt)}` : ''}` : '—'),
    },
    {
      key: 'status',
      header: 'Status',
      render: (v) => <StatusBadge tone={POLICY_STATUS_TONES[v.status]}>{POLICY_STATUS_LABELS[v.status]}</StatusBadge>,
    },
  ];

  return (
    <>
      {back}
      <PageHeader
        title={p.title}
        subtitle={`${p.category}${latest ? ` · ${versionLabel(latest.version)}` : ''} · Owner ${p.owner}`}
        actions={
          <>
            {writer && latest && (latest.status === 'DRAFT' || latest.status === 'CHANGES_REQUESTED') && (
              <Button variant="outline" icon={<SendIcon size={16} />} disabled={busy}
                onClick={() => run(() => policiesApi.submit(latest.id))}>
                Submit for approval
              </Button>
            )}
            {reviewer && latest?.status === 'IN_REVIEW' && (
              <Button variant="outline" onClick={() => navigate('/policies/approvals')}>
                Review in queue
              </Button>
            )}
            {reviewer && latest?.status === 'APPROVED' && (
              <Button variant="outline" icon={<CheckIcon size={16} />} disabled={busy}
                onClick={() => run(() => policiesApi.publish(latest.id))}>
                Publish
              </Button>
            )}
            {writer && (!latest || !OPEN.includes(latest.status)) && (
              <Button icon={<UploadIcon size={16} />} onClick={() => navigate(`/policies/${p.id}/versions/new`)}>
                Upload new version
              </Button>
            )}
          </>
        }
      />

      {actionError && (
        <div className="error" role="alert">
          {actionError}
        </div>
      )}

      <section className="ui-card pol-workflow-card">
        <h2 className="ctl-card-title">Approval workflow</h2>
        <ol className="pol-steps">
          {STEPS.map((label, i) => {
            const done = i < step || (i === step && step === 3);
            const state = done ? 'done' : i === step ? 'current' : 'todo';
            return (
              <li key={label} className={`pol-step pol-step-${state}`}>
                <span className="pol-step-mark">{done ? <CheckIcon size={14} /> : i + 1}</span>
                {label}
              </li>
            );
          })}
        </ol>
        {latest?.status === 'CHANGES_REQUESTED' && (
          <p className="pol-review-note">Changes requested: {latest.reviewComment}</p>
        )}
      </section>

      <div className="ctl-detail">
        <div className="ctl-detail-main">
          <section className="ui-card">
            <h2 className="pol-doc-title">{p.title}</h2>
            {shown && (
              <>
                <p className="pol-doc-meta">
                  Version {shown.version} · Effective {formatDate(shown.effectiveDate)}
                </p>
                <div className="pol-file">
                  <FileIcon size={18} />
                  {shown.fileName ?? 'No file name recorded'}
                </div>
                <p className="ctl-description">{shown.changeNote}</p>
              </>
            )}
          </section>

          <DataTable columns={columns} rows={p.versions} rowKey={(v) => String(v.id)} emptyText="No versions yet." />
        </div>

        <div className="ctl-detail-side">
          <section className="ui-card">
            <h2 className="ctl-card-title">Details</h2>
            <dl className="ctl-facts">
              <div>
                <dt>Status</dt>
                <dd>
                  {p.status && (
                    <StatusBadge tone={POLICY_STATUS_TONES[p.status]}>{POLICY_STATUS_LABELS[p.status]}</StatusBadge>
                  )}
                </dd>
              </div>
              <div>
                <dt>Owner</dt>
                <dd>
                  <span className="ctl-owner">
                    <span className="ctl-avatar">{initialsOf(p.owner)}</span>
                    {p.owner}
                  </span>
                </dd>
              </div>
              <div>
                <dt>Approver</dt>
                <dd>
                  {live?.reviewer ? (
                    <span className="ctl-owner">
                      <span className="ctl-avatar">{initialsOf(live.reviewer)}</span>
                      {live.reviewer}
                    </span>
                  ) : (
                    '—'
                  )}
                </dd>
              </div>
              <div>
                <dt>Effective</dt>
                <dd>{shown ? formatDate(shown.effectiveDate) : '—'}</dd>
              </div>
              <div>
                <dt>Expires</dt>
                <dd>{shown ? formatDate(shown.expiryDate) : '—'}</dd>
              </div>
            </dl>
          </section>

          <section className="ui-card">
            <h2 className="ctl-card-title">Linked controls</h2>
            {p.controls.length === 0 ? (
              <p className="ctl-links-empty">No controls linked.</p>
            ) : (
              <div className="pol-tags">
                {p.controls.map((code) => (
                  <Link key={code} to="/controls" className="pol-tag">
                    {code}
                  </Link>
                ))}
              </div>
            )}
          </section>

          {daysLeft !== null && daysLeft <= 30 && (
            <div className={daysLeft < 0 ? 'pol-alert pol-alert-danger' : 'pol-alert'} role="status">
              <ClockIcon size={16} />
              {daysLeft < 0
                ? `Expired ${-daysLeft} day${daysLeft === -1 ? '' : 's'} ago. Upload a new version to close the gap.`
                : `Expires in ${daysLeft} day${daysLeft === 1 ? '' : 's'}. Start a review to avoid a compliance gap.`}
            </div>
          )}
        </div>
      </div>
    </>
  );
}
