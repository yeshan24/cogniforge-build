import { useEffect, useMemo, useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { ApiError } from '../../api/client';
import {
  CATEGORY_LABELS,
  STATUS_LABELS,
  STATUS_TONES,
  controlsApi,
  initialsOf,
  policyLabel,
} from '../../api/controls';
import type { Control, ControlCategory, ControlStatus } from '../../api/controls';
import { useAuth } from '../../auth/AuthContext';
import { canWriteControls } from '../../auth/roles';
import Button from '../../components/Button';
import DataTable from '../../components/DataTable';
import type { Column } from '../../components/DataTable';
import { LayersIcon, PlusIcon, SearchIcon } from '../../components/Icons';
import PageHeader from '../../components/PageHeader';
import StatCard from '../../components/StatCard';
import StatusBadge from '../../components/StatusBadge';
import LinkList from './LinkList';
import { useControlRelations } from './useControlRelations';

const CATEGORIES = Object.keys(CATEGORY_LABELS) as ControlCategory[];
const STATUSES = Object.keys(STATUS_LABELS) as ControlStatus[];

const COLUMNS: Column<Control>[] = [
  { key: 'code', header: 'ID', render: (c) => c.code },
  { key: 'name', header: 'Control', render: (c) => c.name },
  { key: 'category', header: 'Category', render: (c) => CATEGORY_LABELS[c.category] },
  { key: 'reqs', header: 'Reqs', render: (c) => c.requirementCount },
  { key: 'evidence', header: 'Evidence', render: (c) => `${c.evidenceApproved}/${c.evidenceTotal}` },
  {
    key: 'status',
    header: 'Status',
    render: (c) => <StatusBadge tone={STATUS_TONES[c.status]}>{STATUS_LABELS[c.status]}</StatusBadge>,
  },
];

export default function ControlLibraryPage() {
  const { role } = useAuth();
  const navigate = useNavigate();
  const [controls, setControls] = useState<Control[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [category, setCategory] = useState<ControlCategory | 'ALL'>('ALL');
  const [status, setStatus] = useState<ControlStatus | 'ALL'>('ALL');
  const [query, setQuery] = useState('');
  const [selectedId, setSelectedId] = useState<number | null>(null);

  useEffect(() => {
    let cancelled = false;
    controlsApi
      .list()
      .then((data) => {
        if (!cancelled) setControls(data);
      })
      .catch((err: unknown) => {
        if (!cancelled) setError(err instanceof ApiError ? err.message : 'Could not load controls.');
      })
      .finally(() => {
        if (!cancelled) setLoading(false);
      });
    return () => {
      cancelled = true;
    };
  }, []);

  const visible = useMemo(() => {
    const q = query.trim().toLowerCase();
    return controls.filter(
      (c) =>
        (category === 'ALL' || c.category === category) &&
        (status === 'ALL' || c.status === status) &&
        (!q || [c.code, c.name, c.ownerName ?? ''].some((text) => text.toLowerCase().includes(q))),
    );
  }, [controls, category, status, query]);

  const count = (s: ControlStatus) => controls.filter((c) => c.status === s).length;
  const selected = controls.find((c) => c.id === selectedId) ?? null;

  return (
    <>
      <PageHeader
        title="Security Control Library"
        subtitle="Controls, ownership and requirement coverage"
        actions={
          <>
            <Button variant="outline" icon={<LayersIcon size={16} />} onClick={() => navigate('/controls/mapping')}>
              Mapping matrix
            </Button>
            {canWriteControls(role) && (
              <Button icon={<PlusIcon size={16} />} onClick={() => navigate('/controls/new')}>
                New control
              </Button>
            )}
          </>
        }
      />

      <div className="ctl-stats">
        <StatCard label="Total controls" value={loading ? '–' : controls.length} tone="info" />
        <StatCard label="Effective" value={loading ? '–' : count('EFFECTIVE')} tone="success" />
        <StatCard label="Needs review" value={loading ? '–' : count('NEEDS_REVIEW')} tone="warning" />
        <StatCard label="Ineffective" value={loading ? '–' : count('INEFFECTIVE')} tone="danger" />
      </div>

      <div className={selected ? 'ctl-layout ctl-layout-panel' : 'ctl-layout'}>
        <div>
          <div className="ctl-toolbar">
            <div className="ctl-chips" role="group" aria-label="Filter by category">
              {(['ALL', ...CATEGORIES] as const).map((value) => (
                <button
                  key={value}
                  type="button"
                  className={category === value ? 'ctl-chip active' : 'ctl-chip'}
                  aria-pressed={category === value}
                  onClick={() => setCategory(value)}
                >
                  {value === 'ALL' ? 'All categories' : CATEGORY_LABELS[value]}
                </button>
              ))}
            </div>
            <div className="ctl-toolbar-right">
              <label className="ctl-search">
                <SearchIcon size={15} />
                <input
                  type="search"
                  placeholder="Search ID, name or owner"
                  aria-label="Search controls"
                  value={query}
                  onChange={(e) => setQuery(e.target.value)}
                />
              </label>
              <select
                className="ctl-select"
                aria-label="Filter by status"
                value={status}
                onChange={(e) => setStatus(e.target.value as ControlStatus | 'ALL')}
              >
                <option value="ALL">All statuses</option>
                {STATUSES.map((s) => (
                  <option key={s} value={s}>
                    {STATUS_LABELS[s]}
                  </option>
                ))}
              </select>
            </div>
          </div>

          <DataTable
            columns={COLUMNS}
            rows={visible}
            rowKey={(c) => String(c.id)}
            loading={loading}
            error={error}
            emptyText={controls.length === 0 ? 'No controls yet.' : 'No controls match these filters.'}
            onRowClick={(c) => setSelectedId(c.id === selectedId ? null : c.id)}
            isRowSelected={(c) => c.id === selectedId}
          />
        </div>

        {selected && <ControlPanel control={selected} />}
      </div>
    </>
  );
}

function ControlPanel({ control }: { control: Control }) {
  const { relations, loading, error } = useControlRelations(control.id);

  return (
    <aside className="ui-card ctl-panel" aria-label={`${control.code} summary`}>
      <Link to={`/controls/${control.id}`} className="ctl-panel-code">
        {control.code}
      </Link>
      <h2 className="ctl-panel-title">
        <Link to={`/controls/${control.id}`}>{control.name}</Link>
      </h2>
      <div className="ctl-panel-meta">
        <StatusBadge tone={STATUS_TONES[control.status]}>{STATUS_LABELS[control.status]}</StatusBadge>
        {control.ownerName && (
          <span className="ctl-owner">
            <span className="ctl-avatar">{initialsOf(control.ownerName)}</span>
            {control.ownerName}
          </span>
        )}
      </div>

      {loading && <p className="muted">Loading linked items...</p>}
      {error && (
        <div className="error" role="alert">
          {error}
        </div>
      )}
      {relations && (
        <>
          <LinkList
            title="Mapped requirements"
            empty="No requirements mapped."
            items={relations.requirements.map((r) => ({ key: `r${r.id}`, label: `${r.clauseRef} ${r.title}` }))}
          />
          <LinkList
            title="Policies"
            empty="No linked policies."
            items={relations.links.policies.map((p) => ({ key: `p${p.id}`, label: policyLabel(p), status: p.status }))}
          />
          <LinkList
            title="Evidence"
            empty="No evidence submitted."
            items={relations.evidence.map((e) => ({ key: `e${e.id}`, label: e.title, status: e.reviewStatus }))}
          />
          <LinkList
            title="Linked actions"
            empty="No linked actions."
            items={relations.links.actions.map((a) => ({
              key: `a${a.id}`,
              label: `ACT-${String(a.id).padStart(3, '0')} ${a.title}`,
              status: a.status,
            }))}
          />
        </>
      )}
    </aside>
  );
}
