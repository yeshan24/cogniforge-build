import { useEffect, useMemo, useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { ApiError } from '../../api/client';
import { actionCode, gapCode } from '../../api/actions';
import { complianceApi } from '../../api/compliance';
import type { GapRow } from '../../api/compliance';
import { useAuth } from '../../auth/AuthContext';
import { canWriteActions } from '../../auth/roles';
import Button from '../../components/Button';
import DataTable from '../../components/DataTable';
import type { Column } from '../../components/DataTable';
import { DownloadIcon, PlusIcon } from '../../components/Icons';
import PageHeader from '../../components/PageHeader';
import StatCard from '../../components/StatCard';
import StatusBadge from '../../components/StatusBadge';

type Filter = 'OPEN' | 'RESOLVED' | 'ALL';

interface Loaded {
  gaps: GapRow[];
  error: string | null;
}

function csvCell(value: string | number | null): string {
  const text = value === null ? '' : String(value);
  return /[",\n]/.test(text) ? `"${text.replace(/"/g, '""')}"` : text;
}

function exportCsv(rows: GapRow[]) {
  const header = ['Gap', 'Description', 'Requirement', 'Source', 'Action', 'Status'];
  const lines = rows.map((g) =>
    [gapCode(g.id), g.description, g.clauseRef, g.assessmentTitle, g.actionId ? actionCode(g.actionId) : '', g.status]
      .map(csvCell)
      .join(','),
  );
  const blob = new Blob([[header.join(','), ...lines].join('\n')], { type: 'text/csv' });
  const url = URL.createObjectURL(blob);
  const link = document.createElement('a');
  link.href = url;
  link.download = 'compliance-gaps.csv';
  link.click();
  URL.revokeObjectURL(url);
}

export default function GapsRegisterPage() {
  const { role } = useAuth();
  const navigate = useNavigate();
  const canAct = canWriteActions(role);
  const [filter, setFilter] = useState<Filter>('OPEN');
  const [loaded, setLoaded] = useState<Loaded | null>(null);

  useEffect(() => {
    let cancelled = false;
    complianceApi
      .gaps()
      .then((gaps) => {
        if (!cancelled) setLoaded({ gaps, error: null });
      })
      .catch((err: unknown) => {
        if (!cancelled) setLoaded({ gaps: [], error: err instanceof ApiError ? err.message : 'Could not load gaps.' });
      });
    return () => {
      cancelled = true;
    };
  }, []);

  const gaps = useMemo(() => loaded?.gaps ?? [], [loaded]);
  const open = gaps.filter((g) => g.status === 'OPEN');
  const visible = filter === 'ALL' ? gaps : gaps.filter((g) => g.status === filter);

  const columns: Column<GapRow>[] = [
    { key: 'gap', header: 'Gap', width: '110px', render: (g) => gapCode(g.id) },
    { key: 'description', header: 'Description', render: (g) => <span className="cmp-cell-text">{g.description}</span> },
    {
      key: 'req',
      header: 'Req.',
      width: '90px',
      render: (g) => (
        <Link to={`/compliance/requirements/${g.requirementId}`} title={g.requirementTitle} className="cmp-link">
          {g.clauseRef}
        </Link>
      ),
    },
    {
      key: 'source',
      header: 'Source',
      width: '200px',
      render: (g) => (
        <Link to={`/compliance/assessments/${g.assessmentId}`} className="cmp-link">
          {g.assessmentTitle}
        </Link>
      ),
    },
    {
      key: 'action',
      header: 'Action',
      width: '110px',
      render: (g) => {
        if (g.actionId) return <Link to={`/actions/${g.actionId}`} className="cmp-link-strong">{actionCode(g.actionId)}</Link>;
        if (g.status === 'OPEN' && canAct) {
          return <Link to={`/actions/new?gapId=${g.id}`} className="cmp-link-create">+ Create</Link>;
        }
        return <span className="muted">—</span>;
      },
    },
    {
      key: 'status',
      header: 'Status',
      width: '130px',
      render: (g) =>
        g.status === 'RESOLVED' ? (
          <StatusBadge tone="success">Resolved</StatusBadge>
        ) : g.actionStatus === 'IN_PROGRESS' ? (
          <StatusBadge tone="info">In progress</StatusBadge>
        ) : (
          <StatusBadge tone="danger">Open</StatusBadge>
        ),
    },
  ];

  return (
    <>
      <PageHeader
        title="Compliance Gaps"
        subtitle="Gaps identified from non-compliant assessment results"
        actions={
          <>
            <Button variant="outline" icon={<DownloadIcon size={16} />} onClick={() => exportCsv(visible)} disabled={visible.length === 0}>
              Export
            </Button>
            {canAct && (
              <Button icon={<PlusIcon size={16} />} onClick={() => navigate('/actions/new')}>
                Create action
              </Button>
            )}
          </>
        }
      />

      <div className="ctl-stats">
        <StatCard variant="accent" label="Open gaps" value={open.length} tone="info" />
        <StatCard variant="accent" label="Without an action" value={open.filter((g) => !g.actionId).length} tone="danger" />
        <StatCard variant="accent" label="Action in progress" value={open.filter((g) => g.actionStatus === 'IN_PROGRESS').length} tone="warning" />
        <StatCard variant="accent" label="Resolved" value={gaps.length - open.length} tone="neutral" />
      </div>

      <div className="ctl-toolbar">
        <div className="ctl-chips" role="group" aria-label="Filter by status">
          {(['OPEN', 'RESOLVED', 'ALL'] as Filter[]).map((f) => (
            <button
              key={f}
              type="button"
              className={filter === f ? 'ctl-chip active' : 'ctl-chip'}
              aria-pressed={filter === f}
              onClick={() => setFilter(f)}
            >
              {f === 'OPEN' ? 'Open' : f === 'RESOLVED' ? 'Resolved' : 'All'}
            </button>
          ))}
        </div>
      </div>

      <DataTable
        columns={columns}
        rows={visible}
        rowKey={(g) => String(g.id)}
        loading={!loaded}
        error={loaded?.error}
        emptyText={filter === 'OPEN' ? 'No open gaps.' : 'No gaps to show.'}
      />
    </>
  );
}
