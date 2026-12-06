import { useEffect, useMemo, useState } from 'react';
import { auditApi, auditEventLabel, auditObject, AUDIT_EVENT_LABELS } from '../../api/audit';
import type { AuditEntry, AuditFilters } from '../../api/audit';
import { controlsApi } from '../../api/controls';
import type { UserOption } from '../../api/controls';
import type { Report } from '../../api/exporting';
import { ROLE_LABELS } from '../../auth/roles';
import DataTable from '../../components/DataTable';
import type { Column } from '../../components/DataTable';
import ExportButtons from '../../components/ExportButtons';
import { CalendarIcon, SearchIcon } from '../../components/Icons';
import LoadMore from '../../components/LoadMore';
import PageHeader from '../../components/PageHeader';
import StatusBadge from '../../components/StatusBadge';
import { usePagedList } from '../../components/usePagedList';
import UsersTabs from './UsersTabs';

const RANGES = [
  { value: '1', label: 'Last 24 hours' },
  { value: '7', label: 'Last 7 days' },
  { value: '30', label: 'Last 30 days' },
  { value: '90', label: 'Last 90 days' },
  { value: 'all', label: 'All time' },
] as const;
type Range = (typeof RANGES)[number]['value'];

/** "20 Oct · 10:42" in the viewer's time zone. */
function formatTime(iso: string): string {
  const d = new Date(iso);
  const day = d.toLocaleDateString('en-GB', { day: 'numeric', month: 'short' });
  const time = d.toLocaleTimeString('en-GB', { hour: '2-digit', minute: '2-digit' });
  return `${day} · ${time}`;
}

/** Start of a range as an ISO instant, fixed when the range is chosen so later pages use the same window. */
const since = (range: Range) =>
  range === 'all' ? undefined : new Date(Date.now() - Number(range) * 86_400_000).toISOString();

// The name and email stored on the event when it was written, never the account's current ones.
const actorName = (e: AuditEntry) => e.actorName ?? (e.actorUserId !== null ? `User #${e.actorUserId}` : 'Unknown');
const roleLabel = (e: AuditEntry) => (e.actorRole ? (ROLE_LABELS[e.actorRole] ?? e.actorRole) : '');
const resultLabel = (e: AuditEntry) => (e.outcome === 'SUCCESS' ? 'Success' : 'Failed');

export default function ActivityLogPage() {
  const [search, setSearch] = useState('');
  const [q, setQ] = useState('');
  const [actor, setActor] = useState('');
  const [type, setType] = useState('');
  const [range, setRange] = useState<Range>('7');
  const [from, setFrom] = useState(() => since('7'));
  const [users, setUsers] = useState<UserOption[]>([]);

  // Search runs on the server, a moment after typing stops.
  useEffect(() => {
    const timer = window.setTimeout(() => setQ(search.trim()), 300);
    return () => window.clearTimeout(timer);
  }, [search]);

  useEffect(() => {
    controlsApi.users().then(setUsers).catch(() => setUsers([]));
  }, []);

  const filters = useMemo<AuditFilters>(
    () => ({
      q: q || undefined,
      actor: actor ? Number(actor) : undefined,
      type: type || undefined,
      from,
    }),
    [q, actor, type, from],
  );
  const list = usePagedList((page) => auditApi.list(filters, page), 'Could not load the activity log.', filters);

  const columns: Column<AuditEntry>[] = [
    { key: 'time', header: 'Time', width: '140px', render: (e) => <time dateTime={e.time}>{formatTime(e.time)}</time> },
    {
      key: 'user',
      header: 'User',
      render: (e) => (
        <span className="log-user">
          <span title={e.actorEmail ?? undefined}>{actorName(e)}</span>
          {e.actorRole && <span className="log-role">{roleLabel(e)}</span>}
        </span>
      ),
    },
    { key: 'action', header: 'Action', render: (e) => auditEventLabel(e.eventType) },
    { key: 'object', header: 'Object', render: (e) => <span className="log-object">{auditObject(e)}</span> },
    {
      key: 'result',
      header: 'Result',
      width: '110px',
      render: (e) => <StatusBadge tone={e.outcome === 'SUCCESS' ? 'success' : 'danger'}>{resultLabel(e)}</StatusBadge>,
    },
  ];

  function report(): Report {
    const parts = [
      RANGES.find((r) => r.value === range)?.label,
      type && auditEventLabel(type),
      actor && users.find((u) => String(u.id) === actor)?.fullName,
      q && `"${q}"`,
    ].filter(Boolean);
    return {
      title: 'Activity log',
      fileName: 'activity-log',
      subtitle: `${parts.join(' · ')} · ${list.rows.length} event${list.rows.length === 1 ? '' : 's'}`,
      head: ['Time', 'User', 'Email', 'User ID', 'Role', 'Action', 'Object', 'Result'],
      body: list.rows.map((e) => [
        new Date(e.time).toLocaleString('en-GB'),
        actorName(e),
        e.actorEmail,
        e.actorUserId,
        roleLabel(e),
        auditEventLabel(e.eventType),
        auditObject(e),
        resultLabel(e),
      ]),
    };
  }

  return (
    <>
      <PageHeader
        title="Activity Log"
        subtitle="Audit trail of sign-ins, changes and approvals"
        actions={<ExportButtons label="Export" report={report} disabled={list.loading || list.rows.length === 0} />}
      />
      <UsersTabs />

      <div className="log-filters">
        <label className="ctl-search">
          <SearchIcon size={15} />
          <input
            type="search"
            placeholder="Search activity..."
            aria-label="Search activity"
            maxLength={100}
            value={search}
            onChange={(e) => setSearch(e.target.value)}
          />
        </label>
        <select className="ctl-select" aria-label="Filter by user" value={actor} onChange={(e) => setActor(e.target.value)}>
          <option value="">All users</option>
          {users.map((u) => (
            <option key={u.id} value={u.id}>
              {u.fullName}
            </option>
          ))}
        </select>
        <select className="ctl-select" aria-label="Filter by action" value={type} onChange={(e) => setType(e.target.value)}>
          <option value="">All actions</option>
          {Object.entries(AUDIT_EVENT_LABELS).map(([code, label]) => (
            <option key={code} value={code}>
              {label}
            </option>
          ))}
        </select>
        <label className="log-range">
          <CalendarIcon size={15} />
          <select className="ctl-select" aria-label="Date range" value={range} onChange={(e) => {
              const next = e.target.value as Range;
              setRange(next);
              setFrom(since(next));
            }}>
            {RANGES.map((r) => (
              <option key={r.value} value={r.value}>
                {r.label}
              </option>
            ))}
          </select>
        </label>
      </div>

      <DataTable
        columns={columns}
        rows={list.rows}
        rowKey={(e) => String(e.id)}
        loading={list.loading}
        error={list.error}
        emptyText="No activity matches these filters."
        label="Activity log"
      />
      <LoadMore count={list.rows.length} hasMore={list.hasMore} loading={list.loadingMore} onLoadMore={list.loadMore} />
    </>
  );
}
