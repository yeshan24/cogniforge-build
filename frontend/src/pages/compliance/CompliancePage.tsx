import { useEffect, useMemo, useState } from 'react';
import type { FormEvent } from 'react';
import { useNavigate } from 'react-router-dom';
import { ApiError } from '../../api/client';
import type { Framework } from '../../api/client';
import { formatDate } from '../../api/actions';
import {
  REQUIREMENT_STATUS,
  complianceApi,
  frameworkLabel,
  percentTone,
  progressPercent,
  readinessPercent,
  requirementDomain,
} from '../../api/compliance';
import { chooseFramework, pickFramework, useChosenFramework } from '../../api/frameworkChoice';
import type { AssessmentSummary, RequirementStatusRow } from '../../api/compliance';
import { useAuth } from '../../auth/AuthContext';
import { canWriteAssessments, canWriteFrameworks } from '../../auth/roles';
import Button from '../../components/Button';
import DataTable from '../../components/DataTable';
import type { Column } from '../../components/DataTable';
import FormField from '../../components/FormField';
import { CheckIcon, ShieldIcon } from '../../components/Icons';
import Modal from '../../components/Modal';
import PageHeader from '../../components/PageHeader';
import StatusBadge from '../../components/StatusBadge';

interface Loaded<T> {
  key: string;
  data: T;
  error: string | null;
}

const errorText = (err: unknown, fallback: string) => (err instanceof ApiError ? err.message : fallback);

export default function CompliancePage() {
  const { role } = useAuth();
  const navigate = useNavigate();
  const canRun = canWriteAssessments(role);
  const canAddFramework = canWriteFrameworks(role);

  const [frameworks, setFrameworks] = useState<Framework[]>([]);
  const code = pickFramework(frameworks, useChosenFramework());
  const [requirements, setRequirements] = useState<Loaded<RequirementStatusRow[]> | null>(null);
  const [assessments, setAssessments] = useState<Loaded<AssessmentSummary[]> | null>(null);
  const [domain, setDomain] = useState<string | null>(null);
  const [modalOpen, setModalOpen] = useState(false);

  useEffect(() => {
    let cancelled = false;
    complianceApi
      .frameworks()
      .then((rows) => {
        if (cancelled) return;
        setFrameworks(rows);
      })
      .catch((err: unknown) => {
        if (!cancelled) setRequirements({ key: '', data: [], error: errorText(err, 'Could not load frameworks.') });
      });
    complianceApi
      .assessments()
      .then((data) => {
        if (!cancelled) setAssessments({ key: 'all', data, error: null });
      })
      .catch((err: unknown) => {
        if (!cancelled) setAssessments({ key: 'all', data: [], error: errorText(err, 'Could not load assessments.') });
      });
    return () => {
      cancelled = true;
    };
  }, []);

  useEffect(() => {
    if (!code) return;
    let cancelled = false;
    complianceApi
      .requirements(code)
      .then((data) => {
        if (!cancelled) setRequirements({ key: code, data, error: null });
      })
      .catch((err: unknown) => {
        if (!cancelled) setRequirements({ key: code, data: [], error: errorText(err, 'Could not load requirements.') });
      });
    return () => {
      cancelled = true;
    };
  }, [code]);

  const framework = frameworks.find((f) => f.code === code) ?? null;
  const currentReqs = requirements && (requirements.key === code || requirements.key === '') ? requirements : null;
  const rows = useMemo(() => currentReqs?.data ?? [], [currentReqs]);

  const domains = useMemo(() => {
    const groups = new Map<string, { label: string; items: RequirementStatusRow[] }>();
    for (const r of rows) {
      const { key, label } = requirementDomain(r);
      const group = groups.get(key) ?? { label, items: [] };
      group.items.push(r);
      groups.set(key, group);
    }
    return [...groups.entries()].map(([key, g]) => ({ key, label: g.label, items: g.items, percent: readinessPercent(g.items) }));
  }, [rows]);

  // One domain is always selected, as in the design; the first one until the user picks another.
  const activeDomain = domains.some((d) => d.key === domain) ? domain : (domains[0]?.key ?? null);
  const visible = activeDomain ? rows.filter((r) => requirementDomain(r).key === activeDomain) : rows;
  const frameworkAssessments = (assessments?.data ?? []).filter((a) => !code || a.frameworkCode === code);
  const inProgress = frameworkAssessments.find((a) => a.assessedItems < a.totalItems) ?? null;

  const requirementColumns: Column<RequirementStatusRow>[] = [
    { key: 'id', header: 'ID', width: '110px', render: (r) => r.clauseRef },
    { key: 'title', header: 'Requirement', render: (r) => <span className="cmp-cell-text">{r.title}</span> },
    { key: 'controls', header: 'Controls', width: '96px', render: (r) => r.controlCount },
    {
      key: 'status',
      header: 'Status',
      width: '150px',
      render: (r) => {
        const [label, tone] = REQUIREMENT_STATUS[r.status];
        return <StatusBadge tone={tone}>{label}</StatusBadge>;
      },
    },
  ];

  const assessmentColumns: Column<AssessmentSummary>[] = [
    { key: 'title', header: 'Assessment', render: (a) => a.title },
    { key: 'by', header: 'Created by', width: '200px', render: (a) => a.createdByName },
    { key: 'created', header: 'Created', width: '130px', render: (a) => formatDate(a.createdAt) },
    {
      key: 'progress',
      header: 'Progress',
      width: '180px',
      render: (a) => (
        <span className="cmp-progress-cell">
          <span className="ui-progress">
            <span className="ui-progress-bar ui-tone-info" style={{ width: `${progressPercent(a)}%` }} />
          </span>
          {a.assessedItems}/{a.totalItems}
        </span>
      ),
    },
    {
      key: 'failed',
      header: 'Non-compliant',
      width: '130px',
      render: (a) => (a.failedItems > 0 ? <StatusBadge tone="danger">{a.failedItems}</StatusBadge> : '0'),
    },
  ];

  return (
    <>
      <PageHeader
        title="Compliance Management"
        subtitle={`Frameworks, requirements and assessments${framework ? ` · ${frameworkLabel(framework)}` : ''}`}
        actions={
          <>
            <Button variant="outline" icon={<ShieldIcon size={16} />} onClick={() => navigate('/compliance/gaps')}>
              Gaps register
            </Button>
            {canRun && (
              <Button icon={<CheckIcon size={16} />} onClick={() => setModalOpen(true)} disabled={!framework}>
                Run assessment
              </Button>
            )}
          </>
        }
      />

      <div className="cmp-tabs" role="tablist" aria-label="Frameworks">
        {frameworks.map((f) => (
          <button
            key={f.code}
            type="button"
            role="tab"
            aria-selected={f.code === code}
            className={f.code === code ? 'cmp-tab active' : 'cmp-tab'}
            onClick={() => {
              chooseFramework(f.code);
              setDomain(null);
            }}
          >
            {frameworkLabel(f)}
          </button>
        ))}
        {canAddFramework && (
          <button type="button" className="cmp-tab" onClick={() => navigate('/frameworks?add=1')}>
            + Add framework
          </button>
        )}
      </div>

      <div className="cmp-overview">
        <section className="ui-card cmp-domains" aria-label="Requirement domains">
          <h3 className="cmp-card-title">Requirement domains</h3>
          {!currentReqs && <p className="muted">Loading...</p>}
          {domains.map((d) => (
            <button
              key={d.key}
              type="button"
              className={activeDomain === d.key ? 'cmp-domain active' : 'cmp-domain'}
              aria-pressed={activeDomain === d.key}
              onClick={() => setDomain(d.key)}
            >
              <span className="cmp-domain-head">
                <span className="cmp-domain-name">{d.label}</span>
                <span className="cmp-domain-pct">{d.percent}%</span>
              </span>
              <span className="ui-progress">
                <span className={`ui-progress-bar ui-tone-${percentTone(d.percent)}`} style={{ width: `${d.percent}%` }} />
              </span>
              <span className="cmp-domain-count">{d.items.length} requirements</span>
            </button>
          ))}
        </section>

        <div className="cmp-overview-main">
          {inProgress && (
            <section className="ui-card cmp-banner">
              <span className="cmp-banner-icon">
                <CheckIcon size={18} />
              </span>
              <div className="cmp-banner-text">
                <strong>Assessment in progress · {inProgress.title}</strong>
                <span>
                  {inProgress.assessedItems} of {inProgress.totalItems} checklist items completed
                </span>
              </div>
              <span className="ui-progress cmp-banner-bar">
                <span className="ui-progress-bar ui-tone-info" style={{ width: `${progressPercent(inProgress)}%` }} />
              </span>
              <Button onClick={() => navigate(`/compliance/assessments/${inProgress.id}`)}>Continue</Button>
            </section>
          )}
          <DataTable
            columns={requirementColumns}
            rows={visible}
            rowKey={(r) => String(r.id)}
            loading={!currentReqs}
            error={currentReqs?.error}
            emptyText="No requirements in this framework."
            onRowClick={(r) => navigate(`/compliance/requirements/${r.id}`)}
          />
        </div>
      </div>

      <h2 className="ui-section-title">Assessments</h2>
      <DataTable
        columns={assessmentColumns}
        rows={frameworkAssessments}
        rowKey={(a) => String(a.id)}
        loading={!assessments}
        error={assessments?.error}
        emptyText={canRun ? 'No assessments yet. Use Run assessment to start one.' : 'No assessments yet.'}
        onRowClick={(a) => navigate(`/compliance/assessments/${a.id}`)}
      />

      {framework && (
        <RunAssessmentModal
          open={modalOpen}
          framework={framework}
          onClose={() => setModalOpen(false)}
          onCreated={(id) => navigate(`/compliance/assessments/${id}`)}
        />
      )}
    </>
  );
}

interface RunAssessmentModalProps {
  open: boolean;
  framework: Framework;
  onClose: () => void;
  onCreated: (id: number) => void;
}

function RunAssessmentModal({ open, framework, onClose, onCreated }: RunAssessmentModalProps) {
  const [title, setTitle] = useState('');
  const [error, setError] = useState<string | null>(null);
  const [saving, setSaving] = useState(false);

  async function submit(event: FormEvent) {
    event.preventDefault();
    const trimmed = title.trim();
    if (!trimmed) {
      setError('Give the assessment a title.');
      return;
    }
    setSaving(true);
    setError(null);
    try {
      const { id } = await complianceApi.createAssessment(trimmed, framework.id);
      onCreated(id);
    } catch (err) {
      setError(errorText(err, 'Could not start the assessment.'));
      setSaving(false);
    }
  }

  return (
    <Modal
      open={open}
      title="Run assessment"
      onClose={onClose}
      footer={
        <>
          <Button variant="outline" onClick={onClose}>
            Cancel
          </Button>
          <Button type="submit" form="run-assessment" disabled={saving}>
            {saving ? 'Starting...' : 'Start assessment'}
          </Button>
        </>
      }
    >
      <form id="run-assessment" onSubmit={submit} noValidate>
        <p className="muted">
          Creates one checklist item for each of the {framework.clauseCount} requirements in {framework.name}.
        </p>
        <FormField
          label="Title *"
          value={title}
          maxLength={150}
          placeholder="e.g. Q4 internal assessment"
          error={error}
          onChange={(event) => setTitle(event.target.value)}
          autoFocus
        />
      </form>
    </Modal>
  );
}
