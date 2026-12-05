import { useEffect, useState } from 'react';
import { useParams } from 'react-router-dom';
import { ApiError } from '../../api/client';
import {
  ACTION_STATUS_LABELS,
  ACTION_STATUS_TONES,
  actionCode,
  actionsApi,
  formatDate,
  gapCode,
} from '../../api/actions';
import type { Action, ActionStatus } from '../../api/actions';
import { initialsOf } from '../../api/controls';
import { useAuth } from '../../auth/AuthContext';
import { canWriteActions } from '../../auth/roles';
import Button from '../../components/Button';
import { CheckIcon } from '../../components/Icons';
import PageHeader from '../../components/PageHeader';
import StatusBadge from '../../components/StatusBadge';
import BackLink from '../controls/BackLink';

interface Loaded {
  id: number;
  action: Action | null;
  error: string | null;
}

// Same transitions the server allows: OPEN -> IN_PROGRESS -> DONE, OPEN -> DONE.
const NEXT: Record<ActionStatus, ActionStatus[]> = {
  OPEN: ['IN_PROGRESS', 'DONE'],
  IN_PROGRESS: ['DONE'],
  DONE: [],
};

const NEXT_LABELS: Record<ActionStatus, string> = {
  OPEN: 'Reopen',
  IN_PROGRESS: 'Mark in progress',
  DONE: 'Mark done',
};

export default function ActionDetailPage() {
  const id = Number(useParams().id);
  const { role } = useAuth();
  const [loaded, setLoaded] = useState<Loaded | null>(null);
  const [saving, setSaving] = useState(false);
  const [statusError, setStatusError] = useState<string | null>(null);

  useEffect(() => {
    let cancelled = false;
    actionsApi
      .get(id)
      .then((action) => {
        if (!cancelled) setLoaded({ id, action, error: null });
      })
      .catch((err: unknown) => {
        if (!cancelled) {
          setLoaded({ id, action: null, error: err instanceof ApiError ? err.message : 'Could not load action.' });
        }
      });
    return () => {
      cancelled = true;
    };
  }, [id]);

  async function changeStatus(next: ActionStatus) {
    setSaving(true);
    setStatusError(null);
    try {
      await actionsApi.setStatus(id, next);
      const action = await actionsApi.get(id);
      setLoaded({ id, action, error: null });
    } catch (err) {
      setStatusError(err instanceof ApiError ? err.message : 'Could not update the status.');
    } finally {
      setSaving(false);
    }
  }

  const back = <BackLink to="/actions" label="Back to Actions" />;
  const current = loaded?.id === id ? loaded : null;
  if (!current) return <p className="muted">Loading action...</p>;
  if (!current.action) {
    return (
      <>
        {back}
        <div className="error" role="alert">
          {current.error}
        </div>
      </>
    );
  }

  const a = current.action;
  const subtitle = [
    `Created ${formatDate(a.createdAt)} from ${gapCode(a.gapId)}`,
    a.assigneeName ? `Assigned to ${a.assigneeName}` : 'Unassigned',
  ].join(' · ');
  const nextSteps = canWriteActions(role) ? NEXT[a.status] : [];

  return (
    <>
      {back}
      <PageHeader
        title={`${actionCode(a.id)} · ${a.title}`}
        subtitle={subtitle}
        actions={nextSteps.map((next, i) => (
          <Button
            key={next}
            variant={i === 0 ? 'primary' : 'outline'}
            icon={<CheckIcon size={16} />}
            disabled={saving}
            onClick={() => changeStatus(next)}
          >
            {NEXT_LABELS[next]}
          </Button>
        ))}
      />

      {statusError && (
        <div className="error" role="alert">
          {statusError}
        </div>
      )}

      <div className="ctl-detail">
        <div className="ctl-detail-main">
          <section className="ui-card">
            <h3 className="ctl-links-title">Corrective action</h3>
            <p className="ctl-description">{a.description || 'No description yet.'}</p>
            <h3 className="ctl-links-title act-gap-heading">Linked gap</h3>
            <p className="ctl-description">
              {gapCode(a.gapId)} · {a.gapDescription}
            </p>
          </section>

          <section className="ui-card">
            <h2 className="ctl-card-title">Activity</h2>
            <ol className="act-timeline">
              {a.completedAt && (
                <li className="act-timeline-done">
                  <strong>Action completed</strong>
                  <span>{formatDate(a.completedAt)}</span>
                </li>
              )}
              {a.overdue && (
                <li className="act-timeline-overdue">
                  <strong>Overdue since {formatDate(a.dueDate)}</strong>
                  <span>Due date passed before completion</span>
                </li>
              )}
              <li>
                <strong>Action created from {gapCode(a.gapId)}</strong>
                <span>
                  {a.createdByName} · {formatDate(a.createdAt)}
                </span>
              </li>
            </ol>
          </section>
        </div>

        <div className="ctl-detail-side">
          <section className="ui-card">
            <h2 className="ctl-card-title">Details</h2>
            <dl className="ctl-facts">
              <div>
                <dt>Status</dt>
                <dd>
                  <StatusBadge tone={ACTION_STATUS_TONES[a.status]}>{ACTION_STATUS_LABELS[a.status]}</StatusBadge>
                </dd>
              </div>
              <div>
                <dt>Owner</dt>
                <dd>
                  {a.assigneeName ? (
                    <span className="ctl-owner">
                      <span className="ctl-avatar">{initialsOf(a.assigneeName)}</span>
                      {a.assigneeName}
                    </span>
                  ) : (
                    'Unassigned'
                  )}
                </dd>
              </div>
              <div>
                <dt>Due</dt>
                <dd className={a.overdue ? 'act-due-overdue' : undefined}>
                  {formatDate(a.dueDate)}
                  {a.overdue && ' · Overdue'}
                </dd>
              </div>
              <div>
                <dt>Gap</dt>
                <dd>
                  <span className="act-tag">{gapCode(a.gapId)}</span>
                </dd>
              </div>
              <div>
                <dt>Requirement</dt>
                <dd>
                  <span className="act-tag">{a.clauseRef}</span>
                </dd>
              </div>
            </dl>
          </section>

          <section className="ui-card">
            <h2 className="ctl-card-title">Resolution verification</h2>
            <p className="ctl-description muted">
              When the last action on a gap is marked done, the gap is resolved and its readiness score updates.
            </p>
          </section>
        </div>
      </div>
    </>
  );
}
