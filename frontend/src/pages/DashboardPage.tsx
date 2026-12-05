import { useEffect, useMemo, useState } from 'react';
import type { ReactNode } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { ApiError, api, saveBlob } from '../api/client';
import type { Framework } from '../api/client';
import { actionsApi, gapCode } from '../api/actions';
import type { Action } from '../api/actions';
import { DOMAIN_NAMES, complianceApi, domainOf, frameworkLabel, readinessPercent } from '../api/compliance';
import type { GapRow, RequirementStatusRow } from '../api/compliance';
import { controlsApi, initialsOf, linkStatus } from '../api/controls';
import type { Control } from '../api/controls';
import { evidenceApi } from '../api/evidence';
import type { EvidenceSummary } from '../api/evidence';
import { daysUntil, policiesApi } from '../api/policies';
import type { PolicySummary } from '../api/policies';
import { useAuth } from '../auth/AuthContext';
import { canWriteActions } from '../auth/roles';
import Button from '../components/Button';
import { ClockIcon, DownloadIcon, FileIcon, LayersIcon, PlusIcon, ShieldIcon, WarningIcon } from '../components/Icons';
import PageHeader from '../components/PageHeader';
import StatCard from '../components/StatCard';
import StatusBadge from '../components/StatusBadge';
import type { StatusTone } from '../components/StatusBadge';

interface Readiness {
  framework: string;
  requiredControls: number;
  supportedControls: number;
  openGaps: number;
  score: number;
}

/** One source of data: the rows once loaded, or the error that stopped them. */
interface Source<T> {
  data: T | null;
  error: string | null;
}

const EMPTY: Source<never> = { data: null, error: null };

function settle<T>(promise: Promise<T>, fallback: string): Promise<Source<T>> {
  return promise.then(
    (data) => ({ data, error: null }),
    (err: unknown) => ({ data: null, error: err instanceof ApiError ? err.message : fallback }),
  );
}

interface FrameworkData {
  code: string;
  readiness: Source<Readiness>;
  requirements: Source<RequirementStatusRow[]>;
  gaps: Source<GapRow[]>;
  actions: Source<Action[]>;
}

interface SharedData {
  controls: Source<Control[]>;
  evidence: Source<EvidenceSummary[]>;
  policies: Source<PolicySummary[]>;
}

interface ExpiringItem {
  key: string;
  title: string;
  kind: string;
  days: number;
  to: string;
}

// The design shows themes at 70% and above in green.
const themeTone = (percent: number): StatusTone => (percent >= 70 ? 'success' : percent >= 40 ? 'warning' : 'danger');

const EXPIRING_STATUSES = new Set(['EXPIRING', 'EXPIRED']);

function expiryBadge(days: number): [string, StatusTone] {
  if (days < 0) return ['Expired', 'danger'];
  if (days === 0) return ['Today', 'danger'];
  if (days <= 21) return [`${days} day${days === 1 ? '' : 's'}`, 'warning'];
  return [`${days} days`, 'info'];
}

export default function DashboardPage() {
  const { role } = useAuth();
  const navigate = useNavigate();

  const [frameworks, setFrameworks] = useState<Source<Framework[]>>(EMPTY);
  const [code, setCode] = useState<string | null>(null);
  const [byFramework, setByFramework] = useState<FrameworkData | null>(null);
  const [shared, setShared] = useState<SharedData | null>(null);
  const [loadedAt, setLoadedAt] = useState<Date | null>(null);

  useEffect(() => {
    let cancelled = false;
    settle(complianceApi.frameworks(), 'Could not load frameworks.').then((result) => {
      if (cancelled) return;
      setFrameworks(result);
      setCode((current) => current ?? result.data?.[0]?.code ?? null);
    });
    Promise.all([
      settle(controlsApi.list(), 'Could not load controls.'),
      settle(evidenceApi.list(), 'Could not load evidence.'),
      settle(policiesApi.list(), 'Could not load policies.'),
    ]).then(([controls, evidence, policies]) => {
      if (!cancelled) setShared({ controls, evidence, policies });
    });
    return () => {
      cancelled = true;
    };
  }, []);

  useEffect(() => {
    if (!code) return;
    let cancelled = false;
    Promise.all([
      settle(api.get<Readiness>(`/api/dashboard/readiness/${encodeURIComponent(code)}`), 'Could not load readiness.'),
      settle(complianceApi.requirements(code), 'Could not load requirements.'),
      settle(complianceApi.gaps(), 'Could not load gaps.'),
      settle(actionsApi.list(), 'Could not load actions.'),
    ]).then(([readiness, requirements, gaps, actions]) => {
      if (cancelled) return;
      setByFramework({ code, readiness, requirements, gaps, actions });
      setLoadedAt(new Date());
    });
    return () => {
      cancelled = true;
    };
  }, [code]);

  const current = byFramework && byFramework.code === code ? byFramework : null;
  const framework = frameworks.data?.find((f) => f.code === code) ?? null;
  const label = framework ? frameworkLabel(framework) : 'framework';

  // Gaps and actions are kept to the selected framework through its requirements.
  const requirements = current?.requirements.data ?? null;
  const frameworkGaps = useMemo(() => {
    if (!requirements || !current?.gaps.data) return null;
    const ids = new Set(requirements.map((r) => r.id));
    return current.gaps.data.filter((g) => ids.has(g.requirementId));
  }, [requirements, current]);
  const openGaps = useMemo(() => frameworkGaps?.filter((g) => g.status === 'OPEN') ?? null, [frameworkGaps]);
  const frameworkActions = useMemo(() => {
    if (!frameworkGaps || !current?.actions.data) return null;
    const ids = new Set(frameworkGaps.map((g) => g.id));
    return current.actions.data.filter((a) => ids.has(a.gapId));
  }, [frameworkGaps, current]);

  const domains = useMemo(() => {
    if (!requirements) return [];
    const groups = new Map<string, RequirementStatusRow[]>();
    for (const r of requirements) {
      const key = domainOf(r.clauseRef);
      groups.set(key, [...(groups.get(key) ?? []), r]);
    }
    return [...groups.entries()].map(([key, items]) => ({ key, percent: readinessPercent(items) }));
  }, [requirements]);

  const assigneeByGap = useMemo(() => {
    const map = new Map<number, string>();
    for (const a of frameworkActions ?? []) {
      if (a.assigneeName && a.status !== 'DONE' && !map.has(a.gapId)) map.set(a.gapId, a.assigneeName);
    }
    return map;
  }, [frameworkActions]);

  const expiring = useMemo(() => {
    const items: ExpiringItem[] = [];
    for (const p of shared?.policies.data ?? []) {
      if (p.expiry && EXPIRING_STATUSES.has(p.status)) {
        items.push({ key: `p${p.id}`, title: `${p.title} ${p.version.startsWith('v') ? p.version : `v${p.version}`}`, kind: 'Policy', days: daysUntil(p.expiry), to: `/policies/${p.id}` });
      }
    }
    for (const e of shared?.evidence.data ?? []) {
      if (EXPIRING_STATUSES.has(e.status)) {
        items.push({ key: `e${e.id}`, title: e.title, kind: 'Evidence', days: daysUntil(e.validUntil), to: `/evidence/${e.id}` });
      }
    }
    return items.sort((a, b) => a.days - b.days).slice(0, 4);
  }, [shared]);

  const readiness = current?.readiness.data ?? null;
  const score = readiness ? Math.round(readiness.score) : null;
  const covered = requirements?.filter((r) => r.controlCount > 0).length ?? 0;
  const controls = shared?.controls.data ?? null;
  const countControls = (status: Control['status']) => controls?.filter((c) => c.status === status).length ?? 0;
  const openActions = frameworkActions?.filter((a) => a.status !== 'DONE') ?? [];
  const overdue = openActions.filter((a) => a.overdue).length;
  const withoutAction = openGaps?.filter((g) => g.actionId === null).length ?? 0;
  const priorityGaps = (openGaps ?? []).slice().sort((a, b) => a.createdAt.localeCompare(b.createdAt)).slice(0, 4);

  const errors = [
    frameworks.error,
    current?.readiness.error,
    current?.requirements.error,
    current?.gaps.error,
    current?.actions.error,
    shared?.controls.error,
    shared?.evidence.error,
    shared?.policies.error,
  ].filter((e): e is string => Boolean(e));

  function exportReport() {
    const cell = (v: string | number) => `"${String(v).replace(/"/g, '""')}"`;
    const lines: (string | number)[][] = [
      ['Metric', 'Value'],
      ['Framework', label],
      ['Readiness (%)', score ?? ''],
      ['Requirements with controls', `${covered} / ${requirements?.length ?? 0}`],
      ['Controls effective', `${countControls('EFFECTIVE')} / ${controls?.length ?? 0}`],
      ['Open compliance gaps', openGaps?.length ?? ''],
      ['Overdue actions', overdue],
      ...domains.map((d) => [`${DOMAIN_NAMES[d.key] ?? d.key} controls (${d.key}) (%)`, d.percent]),
    ];
    const csv = lines.map((l) => l.map(cell).join(',')).join('\r\n');
    saveBlob(new Blob([csv], { type: 'text/csv' }), `readiness-${code ?? 'report'}.csv`);
  }

  const loading = (value: unknown, node: ReactNode) => (value === null || value === undefined ? '–' : node);

  return (
    <>
      <PageHeader
        title="Security Readiness Dashboard"
        subtitle={`Live view of ${label} audit readiness${loadedAt ? ` · updated ${loadedAt.toLocaleTimeString('en-GB', { hour: '2-digit', minute: '2-digit' })}` : ''}`}
        actions={
          <>
            <Button variant="outline" icon={<DownloadIcon size={16} />} onClick={exportReport} disabled={!current}>
              Export report
            </Button>
            {canWriteActions(role) && (
              <Button icon={<PlusIcon size={16} />} onClick={() => navigate('/actions/new')}>
                New action
              </Button>
            )}
          </>
        }
      />

      {(frameworks.data?.length ?? 0) > 1 && (
        <div className="cmp-tabs" role="tablist" aria-label="Frameworks">
          {frameworks.data?.map((f) => (
            <button
              key={f.code}
              type="button"
              role="tab"
              aria-selected={f.code === code}
              className={f.code === code ? 'cmp-tab active' : 'cmp-tab'}
              onClick={() => setCode(f.code)}
            >
              {frameworkLabel(f)}
            </button>
          ))}
        </div>
      )}

      {errors.length > 0 && (
        <div className="error" role="alert">
          {errors.join(' ')}
        </div>
      )}

      <div className="dash-top">
        <section className="ui-card dash-readiness" aria-label="Overall readiness">
          <h3 className="dash-card-title">Overall readiness</h3>
          <ReadinessRing percent={score} />
          <p className="dash-readiness-note">
            Project-defined indicator from platform data. It is not an official ISO/IEC 27001 certification score.
          </p>
        </section>

        <StatCard
          label="Requirements covered"
          icon={<ShieldIcon size={18} />}
          tone="success"
          value={loading(requirements, `${covered} / ${requirements?.length ?? 0}`)}
          progress={requirements?.length ? (covered / requirements.length) * 100 : 0}
          hint={requirements && `${requirements.length - covered} requirements still need controls`}
        />
        <StatCard
          label="Controls effective"
          icon={<LayersIcon size={18} />}
          tone="info"
          value={loading(controls, `${countControls('EFFECTIVE')} / ${controls?.length ?? 0}`)}
          progress={controls?.length ? (countControls('EFFECTIVE') / controls.length) * 100 : 0}
          hint={controls && `${countControls('NEEDS_REVIEW')} need review · ${countControls('INEFFECTIVE')} ineffective`}
        />
        <StatCard
          label="Open compliance gaps"
          icon={<WarningIcon size={18} />}
          tone="danger"
          value={loading(openGaps, openGaps?.length)}
          hint={openGaps && `${withoutAction} without a corrective action`}
        />
        <StatCard
          label="Overdue actions"
          icon={<ClockIcon size={18} />}
          tone="warning"
          value={loading(frameworkActions, overdue)}
          hint={frameworkActions && `${openActions.length} open actions in total`}
        />
      </div>

      <div className="dash-grid">
        <section className="ui-card dash-panel" aria-label="Readiness by Annex A theme">
          <div className="dash-panel-head">
            <h3 className="dash-card-title">Readiness by Annex A theme</h3>
            <Link className="dash-more" to="/compliance">
              View framework →
            </Link>
          </div>
          {!requirements && <p className="muted">Loading...</p>}
          {requirements && domains.length === 0 && <p className="muted">No requirements in this framework.</p>}
          <div className="dash-themes">
            {domains.map((d) => (
              <div key={d.key} className="dash-theme">
                <span className="dash-theme-head">
                  <span>
                    {DOMAIN_NAMES[d.key] ?? d.key} controls ({d.key})
                  </span>
                  <strong>{d.percent}%</strong>
                </span>
                <span className="ui-progress dash-theme-bar">
                  <span className={`ui-progress-bar ui-tone-${themeTone(d.percent)}`} style={{ width: `${d.percent}%` }} />
                </span>
              </div>
            ))}
          </div>
        </section>

        <section className="ui-card dash-panel" aria-label="Priority gaps">
          <div className="dash-panel-head">
            <h3 className="dash-card-title">Priority gaps</h3>
            <Link className="dash-more" to="/compliance/gaps">
              See all gaps →
            </Link>
          </div>
          {!openGaps && <p className="muted">Loading...</p>}
          {openGaps && openGaps.length === 0 && <p className="muted">No open gaps.</p>}
          <ul className="dash-list">
            {priorityGaps.map((g) => {
              const status = g.actionId === null ? (['No action', 'danger'] as [string, StatusTone]) : linkStatus(g.actionStatus);
              const assignee = assigneeByGap.get(g.id);
              return (
                <li key={g.id}>
                  <Link className="dash-list-text" to={`/compliance/requirements/${g.requirementId}`}>
                    <span className="dash-list-title">{g.description}</span>
                    <span className="dash-list-meta">
                      {gapCode(g.id)} · {g.clauseRef}
                    </span>
                  </Link>
                  {status && <StatusBadge tone={status[1]}>{status[0]}</StatusBadge>}
                  <span className="dash-avatar" title={assignee ?? 'Unassigned'}>
                    {assignee ? initialsOf(assignee) : '–'}
                  </span>
                </li>
              );
            })}
          </ul>
        </section>

        <section className="ui-card dash-panel dash-wide" aria-label="Evidence and documents expiring soon">
          <div className="dash-panel-head">
            <h3 className="dash-card-title">Evidence &amp; documents expiring soon</h3>
            <Link className="dash-more" to="/evidence">
              Manage →
            </Link>
          </div>
          {!shared && <p className="muted">Loading...</p>}
          {shared && expiring.length === 0 && <p className="muted">Nothing is expiring soon.</p>}
          <ul className="dash-list">
            {expiring.map((item) => {
              const [text, tone] = expiryBadge(item.days);
              return (
                <li key={item.key}>
                  <span className="evd-file-icon">
                    <FileIcon size={16} />
                  </span>
                  <Link className="dash-list-text" to={item.to}>
                    <span className="dash-list-title">{item.title}</span>
                    <span className="dash-list-meta">{item.kind}</span>
                  </Link>
                  <StatusBadge tone={tone}>{text}</StatusBadge>
                </li>
              );
            })}
          </ul>
        </section>
      </div>
    </>
  );
}

function ReadinessRing({ percent }: { percent: number | null }) {
  const radius = 80;
  const circumference = 2 * Math.PI * radius;
  const value = Math.max(0, Math.min(100, percent ?? 0));
  return (
    <div className="dash-ring" role="img" aria-label={percent === null ? 'Readiness loading' : `Readiness ${value}%`}>
      <svg viewBox="0 0 200 200" width="176" height="176" aria-hidden="true">
        <circle className="dash-ring-track" cx="100" cy="100" r={radius} />
        <circle
          className="dash-ring-value"
          cx="100"
          cy="100"
          r={radius}
          strokeDasharray={`${(value / 100) * circumference} ${circumference}`}
          transform="rotate(-90 100 100)"
        />
      </svg>
      <span className="dash-ring-label">
        <strong>{percent === null ? '–' : `${value}%`}</strong>
        <span>readiness</span>
      </span>
    </div>
  );
}
