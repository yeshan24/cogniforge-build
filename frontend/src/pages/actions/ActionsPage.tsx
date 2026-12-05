import { useMemo, useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import {
  ACTION_STATUSES,
  ACTION_STATUS_LABELS,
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
import { LinkIcon, PlusIcon, SearchIcon } from '../../components/Icons';
import PageHeader from '../../components/PageHeader';
import LoadMore from '../../components/LoadMore';
import { usePagedList } from '../../components/usePagedList';

type Scope = 'ALL' | 'MINE' | 'OVERDUE';

export default function ActionsPage() {
  const { role } = useAuth();
  const navigate = useNavigate();
  const [scope, setScope] = useState<Scope>('ALL');
  const [status, setStatus] = useState<ActionStatus | 'ALL'>('ALL');
  const [query, setQuery] = useState('');
  const mine = scope === 'MINE';
  const list = usePagedList((page) => actionsApi.list(mine, page), 'Could not load actions.', mine);

  const actions = list.rows;
  const overdueCount = actions.filter((a) => a.overdue).length;

  const visible = useMemo(() => {
    const q = query.trim().toLowerCase();
    return actions.filter(
      (a) =>
        (scope !== 'OVERDUE' || a.overdue) &&
        (!q ||
          [actionCode(a.id), a.title, gapCode(a.gapId), a.assigneeName ?? ''].some((t) => t.toLowerCase().includes(q))),
    );
  }, [actions, scope, query]);

  const columns = status === 'ALL' ? ACTION_STATUSES : [status];
  const scopes: [Scope, string][] = [
    ['ALL', 'All actions'],
    ['MINE', 'Assigned to me'],
    ['OVERDUE', `Overdue ${!list.loading && !mine ? `${overdueCount}${list.hasMore ? '+' : ''}` : ''}`.trim()],
  ];

  return (
    <>
      <PageHeader
        title="Security Action Management"
        subtitle="Corrective actions from compliance gaps, findings and assessments"
        actions={
          canWriteActions(role) && (
            <Button icon={<PlusIcon size={16} />} onClick={() => navigate('/actions/new')}>
              New action
            </Button>
          )
        }
      />

      <div className="ctl-toolbar">
        <div className="ctl-chips" role="group" aria-label="Filter actions">
          {scopes.map(([value, label]) => (
            <button
              key={value}
              type="button"
              className={scope === value ? 'ctl-chip active' : 'ctl-chip'}
              aria-pressed={scope === value}
              onClick={() => setScope(value)}
            >
              {label}
            </button>
          ))}
        </div>
        <div className="ctl-toolbar-right">
          <label className="ctl-search">
            <SearchIcon size={15} />
            <input
              type="search"
              placeholder="Search ID, title, gap or owner"
              aria-label="Search actions"
              value={query}
              onChange={(e) => setQuery(e.target.value)}
            />
          </label>
          <select
            className="ctl-select"
            aria-label="Filter by status"
            value={status}
            onChange={(e) => setStatus(e.target.value as ActionStatus | 'ALL')}
          >
            <option value="ALL">All statuses</option>
            {ACTION_STATUSES.map((s) => (
              <option key={s} value={s}>
                {ACTION_STATUS_LABELS[s]}
              </option>
            ))}
          </select>
        </div>
      </div>

      {list.loading && <p className="muted" role="status">Loading actions...</p>}
      {list.error && (
        <div className="error" role="alert">
          {list.error}
        </div>
      )}
      {!list.loading && !list.error && (
        <>
          {visible.length === 0 && (
            <p className="muted">{actions.length === 0 ? 'No actions yet.' : 'No actions match these filters.'}</p>
          )}
          <div className="act-board" style={{ ['--act-cols' as string]: columns.length }}>
            {columns.map((s) => {
              const items = visible.filter((a) => a.status === s);
              return (
                <section key={s} className="act-column" aria-label={ACTION_STATUS_LABELS[s]}>
                  <h2 className="act-column-title">
                    <span className={`act-dot act-dot-${s.toLowerCase()}`} aria-hidden="true" />
                    {ACTION_STATUS_LABELS[s]}
                    <span className="act-count">{items.length}</span>
                  </h2>
                  {items.map((a) => (
                    <ActionCard key={a.id} action={a} />
                  ))}
                </section>
              );
            })}
          </div>
          <LoadMore count={actions.length} hasMore={list.hasMore} loading={list.loadingMore} onLoadMore={list.loadMore} />
        </>
      )}
    </>
  );
}

function ActionCard({ action: a }: { action: Action }) {
  const due =
    a.status === 'DONE' && a.completedAt
      ? `Closed ${formatDate(a.completedAt, false)}`
      : a.overdue
        ? `Overdue · ${formatDate(a.dueDate, false)}`
        : `Due ${formatDate(a.dueDate, false)}`;
  return (
    <Link to={`/actions/${a.id}`} className={a.overdue ? 'ui-card act-card act-card-overdue' : 'ui-card act-card'}>
      <span className="act-card-code">{actionCode(a.id)}</span>
      <span className="act-card-title">{a.title}</span>
      <span className="act-gap">
        <LinkIcon size={12} />
        {gapCode(a.gapId)}
      </span>
      <span className="act-card-foot">
        <span className={a.overdue ? 'act-due act-due-overdue' : 'act-due'}>{due}</span>
        {a.assigneeName && (
          <span className="ctl-avatar" title={a.assigneeName}>
            {initialsOf(a.assigneeName)}
          </span>
        )}
      </span>
    </Link>
  );
}
