import { useEffect, useState } from 'react';
import { Link, useNavigate, useParams } from 'react-router-dom';
import { ApiError } from '../../api/client';
import { actionCode, formatDate, gapCode } from '../../api/actions';
import { DOMAIN_NAMES, REQUIREMENT_STATUS, complianceApi, domainOf } from '../../api/compliance';
import type { MappedControl, RequirementDetail } from '../../api/compliance';
import { STATUS_LABELS, STATUS_TONES } from '../../api/controls';
import type { ControlStatus } from '../../api/controls';
import { useAuth } from '../../auth/AuthContext';
import { canWriteActions, canWriteControls } from '../../auth/roles';
import Button from '../../components/Button';
import DataTable from '../../components/DataTable';
import type { Column } from '../../components/DataTable';
import { LinkIcon, PlusIcon } from '../../components/Icons';
import PageHeader from '../../components/PageHeader';
import StatusBadge from '../../components/StatusBadge';
import BackLink from '../controls/BackLink';

interface Loaded {
  id: number;
  requirement: RequirementDetail | null;
  error: string | null;
}

const controlColumns: Column<MappedControl>[] = [
  { key: 'id', header: 'ID', width: '96px', render: (c) => c.code },
  { key: 'name', header: 'Control', render: (c) => c.name },
  { key: 'evidence', header: 'Evidence', width: '90px', render: (c) => `${c.evidenceApproved}/${c.evidenceTotal}` },
  {
    key: 'status',
    header: 'Status',
    width: '140px',
    render: (c) => {
      const status = c.status as ControlStatus;
      return <StatusBadge tone={STATUS_TONES[status] ?? 'neutral'}>{STATUS_LABELS[status] ?? c.status}</StatusBadge>;
    },
  },
];

export default function RequirementDetailPage() {
  const id = Number(useParams().id);
  const { role } = useAuth();
  const navigate = useNavigate();
  const [loaded, setLoaded] = useState<Loaded | null>(null);

  useEffect(() => {
    let cancelled = false;
    complianceApi
      .requirement(id)
      .then((requirement) => {
        if (!cancelled) setLoaded({ id, requirement, error: null });
      })
      .catch((err: unknown) => {
        if (!cancelled) {
          setLoaded({ id, requirement: null, error: err instanceof ApiError ? err.message : 'Could not load requirement.' });
        }
      });
    return () => {
      cancelled = true;
    };
  }, [id]);

  const current = loaded?.id === id ? loaded : null;
  const back = <BackLink to="/compliance" label="Back to Compliance" />;
  if (!current) return <p className="muted">Loading requirement...</p>;
  if (!current.requirement) {
    return (
      <>
        {back}
        <div className="error" role="alert">
          {current.error}
        </div>
      </>
    );
  }

  const r = current.requirement;
  const [statusLabel, statusTone] = REQUIREMENT_STATUS[r.status];
  const domain = DOMAIN_NAMES[domainOf(r.clauseRef)];
  const ringTone = r.coverage >= 80 ? 'success' : r.coverage >= 50 ? 'warning' : r.controls.length ? 'danger' : 'neutral';

  return (
    <>
      {back}
      <PageHeader
        title={`${r.clauseRef} ${r.title}`}
        subtitle={[`${r.frameworkName} ${r.frameworkVersion}`, domain && `${domain} controls`].filter(Boolean).join(' · ')}
        actions={
          canWriteControls(role) && (
            <Button icon={<LinkIcon size={16} />} onClick={() => navigate('/controls/mapping')}>
              Map control
            </Button>
          )
        }
      />

      <div className="ctl-detail">
        <div className="ctl-detail-main">
          <section className="ui-card">
            <h3 className="ctl-links-title">Requirement</h3>
            <p className="ctl-description">
              {r.clauseRef} — {r.title}
            </p>
          </section>

          <section className="ui-card cmp-table-card">
            <h3 className="cmp-card-title">Mapped controls</h3>
            <DataTable
              columns={controlColumns}
              rows={r.controls}
              rowKey={(c) => String(c.id)}
              emptyText="No controls are mapped to this requirement yet."
              onRowClick={(c) => navigate(`/controls/${c.id}`)}
            />
          </section>

          <section className="ui-card">
            <h3 className="cmp-card-title">Assessment findings</h3>
            {r.findings.length === 0 ? (
              <p className="ctl-links-empty">No results recorded in any assessment yet.</p>
            ) : (
              <ul className="cmp-findings">
                {r.findings.map((f) => (
                  <li key={f.checklistItemId} className={f.result === 'PASS' ? 'cmp-finding-pass' : 'cmp-finding-fail'}>
                    <strong>{f.result === 'PASS' ? 'Compliant' : 'Non-compliant'}</strong>
                    <span>
                      <Link to={`/compliance/assessments/${f.assessmentId}`} className="cmp-link">
                        {f.assessmentTitle}
                      </Link>
                      {' · '}
                      {formatDate(f.assessedAt)}
                      {f.assessedByName && ` · ${f.assessedByName}`}
                    </span>
                  </li>
                ))}
              </ul>
            )}
          </section>
        </div>

        <div className="ctl-detail-side">
          <section className="ui-card ctl-effect">
            <div
              className={`ctl-ring ctl-ring-${ringTone}`}
              style={{ ['--pct' as string]: `${r.coverage}%` }}
              role="img"
              aria-label={`${r.coverage}% coverage`}
            >
              <span>
                <strong>{r.coverage}%</strong>
                coverage
              </span>
            </div>
            <dl className="ctl-facts">
              <div>
                <dt>Status</dt>
                <dd>
                  <StatusBadge tone={statusTone}>{statusLabel}</StatusBadge>
                </dd>
              </div>
              <div>
                <dt>Controls mapped</dt>
                <dd>{r.controls.length}</dd>
              </div>
              <div>
                <dt>Last assessed</dt>
                <dd>{r.lastAssessedAt ? formatDate(r.lastAssessedAt) : 'Never'}</dd>
              </div>
            </dl>
          </section>

          {r.openGaps.map((g) => (
            <section key={g.id} className="ui-card cmp-gap-card">
              <h3 className="ctl-links-title">Open gap</h3>
              <div className="cmp-gap-head">
                <div>
                  <span className="cmp-check-ref">{gapCode(g.id)}</span>
                  <strong>{g.description}</strong>
                </div>
                <StatusBadge tone="danger">Open</StatusBadge>
              </div>
              {g.actionId ? (
                <Link to={`/actions/${g.actionId}`} className="cmp-link-strong">
                  {actionCode(g.actionId)} · view corrective action
                </Link>
              ) : (
                canWriteActions(role) && (
                  <Button icon={<PlusIcon size={16} />} onClick={() => navigate(`/actions/new?gapId=${g.id}`)}>
                    Create corrective action
                  </Button>
                )
              )}
            </section>
          ))}
        </div>
      </div>
    </>
  );
}
