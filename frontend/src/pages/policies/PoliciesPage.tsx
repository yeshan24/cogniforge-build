import { useEffect, useMemo, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { ApiError } from '../../api/client';
import { formatDate } from '../../api/actions';
import { initialsOf } from '../../api/controls';
import {
  POLICY_FILTERS,
  POLICY_STATUS_LABELS,
  POLICY_STATUS_TONES,
  matchesFilter,
  policiesApi,
  registerCsv,
  versionLabel,
} from '../../api/policies';
import type { PolicyCounts, PolicyStatus, PolicySummary } from '../../api/policies';
import { useAuth } from '../../auth/AuthContext';
import { canWritePolicies } from '../../auth/roles';
import Button from '../../components/Button';
import DataTable from '../../components/DataTable';
import type { Column } from '../../components/DataTable';
import { DownloadIcon, ListCheckIcon, SearchIcon, UploadIcon } from '../../components/Icons';
import PageHeader from '../../components/PageHeader';
import StatCard from '../../components/StatCard';
import StatusBadge from '../../components/StatusBadge';

interface Loaded {
  policies: PolicySummary[];
  counts: PolicyCounts | null;
  error: string | null;
}

function downloadCsv(rows: PolicySummary[]) {
  const url = URL.createObjectURL(new Blob([registerCsv(rows)], { type: 'text/csv;charset=utf-8' }));
  const link = document.createElement('a');
  link.href = url;
  link.download = 'policy-register.csv';
  link.click();
  URL.revokeObjectURL(url);
}

export default function PoliciesPage() {
  const { role } = useAuth();
  const navigate = useNavigate();
  const [loaded, setLoaded] = useState<Loaded | null>(null);
  const [query, setQuery] = useState('');
  const [status, setStatus] = useState<PolicyStatus | 'ALL'>('ALL');

  useEffect(() => {
    let cancelled = false;
    Promise.all([policiesApi.list(), policiesApi.summary()])
      .then(([policies, counts]) => {
        if (!cancelled) setLoaded({ policies, counts, error: null });
      })
      .catch((err: unknown) => {
        if (!cancelled) {
          setLoaded({
            policies: [],
            counts: null,
            error: err instanceof ApiError ? err.message : 'Could not load policies.',
          });
        }
      });
    return () => {
      cancelled = true;
    };
  }, []);

  const policies = useMemo(() => loaded?.policies ?? [], [loaded]);
  const visible = useMemo(() => {
    const q = query.trim().toLowerCase();
    return policies.filter(
      (p) =>
        matchesFilter(p.status, status) &&
        (!q || [p.title, p.category, p.ownerName].some((t) => t.toLowerCase().includes(q))),
    );
  }, [policies, query, status]);

  const expiring = policies.filter((p) => p.status === 'EXPIRING').length;
  const expired = policies.filter((p) => p.status === 'EXPIRED').length;
  const counts = loaded?.counts;
  const stat = (n: number | undefined) => (loaded ? (n ?? '–') : '–');

  const columns: Column<PolicySummary>[] = [
    { key: 'title', header: 'Document', render: (p) => <span className="pol-title">{p.title}</span> },
    { key: 'category', header: 'Category', render: (p) => p.category },
    { key: 'version', header: 'Version', render: (p) => versionLabel(p.version) },
    {
      key: 'status',
      header: 'Status',
      render: (p) => <StatusBadge tone={POLICY_STATUS_TONES[p.status]}>{POLICY_STATUS_LABELS[p.status]}</StatusBadge>,
    },
    {
      key: 'owner',
      header: 'Owner',
      render: (p) => (
        <span className="ctl-owner">
          <span className="ctl-avatar">{initialsOf(p.ownerName)}</span>
          {p.ownerName}
        </span>
      ),
    },
    {
      key: 'expiry',
      header: 'Expiry',
      render: (p) => {
        // Expiry only matters once a version is live; drafts show a dash, as in the design.
        const live = ['APPROVED', 'PUBLISHED', 'EXPIRING', 'EXPIRED'].includes(p.status);
        if (!live || !p.expiry) return '—';
        const cls = p.status === 'EXPIRED' ? 'pol-expiry-expired' : p.status === 'EXPIRING' ? 'pol-expiry-soon' : '';
        return <span className={cls || undefined}>{formatDate(p.expiry)}</span>;
      },
    },
  ];

  return (
    <>
      <PageHeader
        title="Policy & Document Management"
        subtitle="Versioned, approved and expiry-tracked security documents"
        actions={
          <>
            <Button variant="outline" icon={<ListCheckIcon size={16} />} onClick={() => navigate('/policies/approvals')}>
              Approval queue
            </Button>
            <Button
              variant="outline"
              icon={<DownloadIcon size={16} />}
              onClick={() => downloadCsv(visible)}
              disabled={visible.length === 0}
            >
              Export register
            </Button>
            {canWritePolicies(role) && (
              <Button icon={<UploadIcon size={16} />} onClick={() => navigate('/policies/new')}>
                Upload document
              </Button>
            )}
          </>
        }
      />

      <div className="ctl-stats">
        <StatCard label="Draft" value={stat(counts?.draft)} tone="neutral" />
        <StatCard label="In review" value={stat(counts?.inReview)} tone="info" />
        <StatCard label="Approved" value={stat(counts?.approved)} tone="success" />
        <StatCard label="Expiring ≤ 30 days" value={stat(counts?.expiring)} tone="warning" />
      </div>

      {(expiring > 0 || expired > 0) && (
        <div className={expired > 0 ? 'pol-alert pol-alert-danger' : 'pol-alert'} role="status">
          {[
            expired > 0 && `${expired} document${expired === 1 ? ' has' : 's have'} expired`,
            expiring > 0 && `${expiring} expire${expiring === 1 ? 's' : ''} within 30 days`,
          ]
            .filter(Boolean)
            .join(' · ')}
          . Start a review to avoid a compliance gap.
        </div>
      )}

      <div className="ctl-toolbar">
        <label className="ctl-search">
          <SearchIcon size={15} />
          <input
            type="search"
            placeholder="Search title, category or owner"
            aria-label="Search policies"
            value={query}
            onChange={(e) => setQuery(e.target.value)}
          />
        </label>
        <select
          className="ctl-select"
          aria-label="Filter by status"
          value={status}
          onChange={(e) => setStatus(e.target.value as PolicyStatus | 'ALL')}
        >
          <option value="ALL">All statuses</option>
          {POLICY_FILTERS.map((s) => (
            <option key={s} value={s}>
              {POLICY_STATUS_LABELS[s]}
            </option>
          ))}
        </select>
      </div>

      <DataTable
        columns={columns}
        rows={visible}
        rowKey={(p) => String(p.id)}
        loading={!loaded}
        error={loaded?.error}
        emptyText={policies.length === 0 ? 'No documents yet.' : 'No documents match these filters.'}
        onRowClick={(p) => navigate(`/policies/${p.id}`)}
      />
    </>
  );
}
