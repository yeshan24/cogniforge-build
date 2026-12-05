import { useEffect, useMemo, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { ApiError } from '../../api/client';
import { formatDate } from '../../api/actions';
import { initialsOf } from '../../api/controls';
import {
  EVIDENCE_FILTERS,
  EVIDENCE_STATUS_LABELS,
  EVIDENCE_STATUS_TONES,
  EVIDENCE_TYPE_LABELS,
  evidenceApi,
  fileMeta,
  matchesFilter,
  shortName,
  showsExpiry,
} from '../../api/evidence';
import type { EvidenceFilter, EvidenceSummary } from '../../api/evidence';
import { useAuth } from '../../auth/AuthContext';
import { canWriteEvidence } from '../../auth/roles';
import Button from '../../components/Button';
import DataTable from '../../components/DataTable';
import type { Column } from '../../components/DataTable';
import { FileIcon, SearchIcon, UploadIcon } from '../../components/Icons';
import PageHeader from '../../components/PageHeader';
import StatusBadge from '../../components/StatusBadge';
import EvidenceDropZone from './EvidenceDropZone';

interface Loaded {
  rows: EvidenceSummary[];
  error: string | null;
}

export default function EvidencePage() {
  const { role } = useAuth();
  const navigate = useNavigate();
  const [loaded, setLoaded] = useState<Loaded | null>(null);
  const [query, setQuery] = useState('');
  const [filter, setFilter] = useState<EvidenceFilter>('ALL');
  const canWrite = canWriteEvidence(role);

  useEffect(() => {
    let cancelled = false;
    evidenceApi
      .list()
      .then((rows) => {
        if (!cancelled) setLoaded({ rows, error: null });
      })
      .catch((err: unknown) => {
        if (!cancelled) {
          setLoaded({ rows: [], error: err instanceof ApiError ? err.message : 'Could not load evidence.' });
        }
      });
    return () => {
      cancelled = true;
    };
  }, []);

  const rows = useMemo(() => loaded?.rows ?? [], [loaded]);
  const visible = useMemo(() => {
    const q = query.trim().toLowerCase();
    return rows.filter(
      (e) =>
        matchesFilter(e.status, filter) &&
        (!q ||
          [e.title, e.controlCode, e.policyTitle ?? '', e.submittedBy, e.fileName ?? ''].some((t) =>
            t.toLowerCase().includes(q),
          )),
    );
  }, [rows, query, filter]);

  // Picking a file here opens the upload form with it already chosen.
  const startUpload = (file?: File) => navigate('/evidence/new', file ? { state: { file } } : undefined);

  const columns: Column<EvidenceSummary>[] = [
    {
      key: 'file',
      header: 'File',
      width: '30%',
      render: (e) => (
        <span className="evd-file">
          <span className="evd-file-icon">
            <FileIcon size={16} />
          </span>
          <span className="evd-file-text">
            <span className="evd-file-name">{e.title}</span>
            <span className="evd-file-meta">{fileMeta(e)}</span>
          </span>
        </span>
      ),
    },
    { key: 'control', header: 'Control', render: (e) => e.controlCode },
    { key: 'policy', header: 'Policy', render: (e) => e.policyTitle ?? '—' },
    { key: 'type', header: 'Type', render: (e) => <span className="evd-nowrap">{EVIDENCE_TYPE_LABELS[e.evidenceType] ?? e.evidenceType}</span> },
    {
      key: 'by',
      header: 'Uploaded by',
      render: (e) => (
        <span className="ctl-owner evd-nowrap">
          <span className="ctl-avatar">{initialsOf(e.submittedBy)}</span>
          {shortName(e.submittedBy)}
        </span>
      ),
    },
    {
      key: 'expires',
      header: 'Expires',
      render: (e) => {
        if (!showsExpiry(e.status)) return '—';
        const cls = e.status === 'EXPIRED' ? 'pol-expiry-expired' : e.status === 'EXPIRING' ? 'pol-expiry-soon' : '';
        return <span className={`evd-nowrap ${cls}`.trim()}>{formatDate(e.validUntil)}</span>;
      },
    },
    {
      key: 'status',
      header: 'Status',
      render: (e) => <StatusBadge tone={EVIDENCE_STATUS_TONES[e.status]}>{EVIDENCE_STATUS_LABELS[e.status]}</StatusBadge>,
    },
  ];

  return (
    <>
      <PageHeader
        title="Security Evidence"
        subtitle="Proof of control implementation — linked, reviewed and expiry-tracked"
        actions={
          canWrite && (
            <Button icon={<UploadIcon size={16} />} onClick={() => startUpload()}>
              Upload evidence
            </Button>
          )
        }
      />

      {canWrite && <EvidenceDropZone compact onFile={startUpload} />}

      <div className="ctl-toolbar">
        <div className="evd-tabs" role="tablist" aria-label="Filter by status">
          {EVIDENCE_FILTERS.map(([value, label]) => (
            <button
              key={value}
              type="button"
              role="tab"
              aria-selected={filter === value}
              className={filter === value ? 'evd-tab active' : 'evd-tab'}
              onClick={() => setFilter(value)}
            >
              {label} {loaded ? rows.filter((e) => matchesFilter(e.status, value)).length : ''}
            </button>
          ))}
        </div>
        <label className="ctl-search">
          <SearchIcon size={15} />
          <input
            type="search"
            placeholder="Search title, control, policy or uploader"
            aria-label="Search evidence"
            value={query}
            onChange={(e) => setQuery(e.target.value)}
          />
        </label>
      </div>

      <DataTable
        columns={columns}
        rows={visible}
        rowKey={(e) => String(e.id)}
        loading={!loaded}
        error={loaded?.error}
        emptyText={rows.length === 0 ? 'No evidence yet.' : 'No evidence matches these filters.'}
        onRowClick={(e) => navigate(`/evidence/${e.id}`)}
      />
    </>
  );
}
