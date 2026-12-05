import { useEffect, useState } from 'react';
import type { ReactNode } from 'react';
import { useNavigate, useParams } from 'react-router-dom';
import { ApiError } from '../../api/client';
import {
  CATEGORY_LABELS,
  FREQUENCY_LABELS,
  STATUS_LABELS,
  STATUS_TONES,
  controlsApi,
  initialsOf,
  policyLabel,
} from '../../api/controls';
import type { Control } from '../../api/controls';
import { useAuth } from '../../auth/AuthContext';
import { canWriteControls } from '../../auth/roles';
import Button from '../../components/Button';
import { EditIcon, FileIcon, FolderCheckIcon, ListCheckIcon, ShieldIcon } from '../../components/Icons';
import PageHeader from '../../components/PageHeader';
import StatCard from '../../components/StatCard';
import StatusBadge from '../../components/StatusBadge';
import BackLink from './BackLink';
import { useControlRelations } from './useControlRelations';

interface Loaded {
  id: number;
  control: Control | null;
  error: string | null;
}

export default function ControlDetailPage() {
  const id = Number(useParams().id);
  const { role } = useAuth();
  const navigate = useNavigate();
  const [loaded, setLoaded] = useState<Loaded | null>(null);
  const { relations, error: relationsError } = useControlRelations(Number.isFinite(id) ? id : null);

  useEffect(() => {
    let cancelled = false;
    controlsApi
      .get(id)
      .then((control) => {
        if (!cancelled) setLoaded({ id, control, error: null });
      })
      .catch((err: unknown) => {
        if (!cancelled) setLoaded({ id, control: null, error: err instanceof ApiError ? err.message : 'Could not load control.' });
      });
    return () => {
      cancelled = true;
    };
  }, [id]);

  const current = loaded?.id === id ? loaded : null;
  if (!current) return <p className="muted">Loading control...</p>;
  if (!current.control) {
    return (
      <>
        <BackLink />
        <div className="error" role="alert">
          {current.error}
        </div>
      </>
    );
  }

  const c = current.control;
  const percent = c.evidenceTotal === 0 ? 0 : Math.round((c.evidenceApproved / c.evidenceTotal) * 100);
  const subtitle = [CATEGORY_LABELS[c.category], c.ownerName && `Owner ${c.ownerName}`].filter(Boolean).join(' · ');

  return (
    <>
      <BackLink />
      <PageHeader
        title={`${c.code} · ${c.name}`}
        subtitle={subtitle}
        actions={
          canWriteControls(role) && (
            <Button variant="outline" icon={<EditIcon size={16} />} onClick={() => navigate(`/controls/${c.id}/edit`)}>
              Edit
            </Button>
          )
        }
      />

      <div className="ctl-detail">
        <div className="ctl-detail-main">
          <section className="ui-card">
            <h3 className="ctl-links-title">Description &amp; implementation</h3>
            <p className="ctl-description">{c.description || 'No description yet.'}</p>
          </section>

          {relationsError && (
            <div className="error" role="alert">
              {relationsError}
            </div>
          )}
          <div className="ctl-rel-grid">
            <RelationCard icon={<ShieldIcon size={16} />} title="Requirements" empty="None mapped"
              items={relations?.requirements.map((r) => ({ key: r.id, label: r.clauseRef, title: r.title }))} />
            <RelationCard icon={<FileIcon size={16} />} title="Policies" empty="None linked"
              items={relations?.links.policies.map((p) => ({ key: p.id, label: policyLabel(p) }))} />
            <RelationCard icon={<FolderCheckIcon size={16} />} title="Evidence" empty="None submitted"
              items={relations?.evidence.map((e) => ({ key: e.id, label: e.title }))} />
            <RelationCard icon={<ListCheckIcon size={16} />} title="Actions" empty="None linked"
              items={relations?.links.actions.map((a) => ({
                key: a.id,
                label: `ACT-${String(a.id).padStart(3, '0')} ${a.title}`,
              }))} />
          </div>
        </div>

        <div className="ctl-detail-side">
          <section className="ui-card ctl-effect">
            <StatusBadge tone={STATUS_TONES[c.status]}>{STATUS_LABELS[c.status]}</StatusBadge>
            <div
              className={`ctl-ring ctl-ring-${STATUS_TONES[c.status]}`}
              style={{ ['--pct' as string]: `${percent}%` }}
              role="img"
              aria-label={`${percent}% effectiveness`}
            >
              <span>
                <strong>{percent}%</strong>
                effectiveness
              </span>
            </div>
            <dl className="ctl-facts">
              <div>
                <dt>Owner</dt>
                <dd>
                  {c.ownerName ? (
                    <span className="ctl-owner">
                      <span className="ctl-avatar">{initialsOf(c.ownerName)}</span>
                      {c.ownerName}
                    </span>
                  ) : (
                    'Unassigned'
                  )}
                </dd>
              </div>
              <div>
                <dt>Test frequency</dt>
                <dd>{FREQUENCY_LABELS[c.testFrequency]}</dd>
              </div>
            </dl>
          </section>
          <StatCard
            label="Evidence coverage"
            value={`${c.evidenceApproved} of ${c.evidenceTotal}`}
            hint="required evidence items approved"
            progress={percent}
            tone="info"
          />
        </div>
      </div>
    </>
  );
}

interface RelationItem {
  key: number;
  label: string;
  title?: string;
}

function RelationCard({ icon, title, items, empty }: { icon: ReactNode; title: string; items?: RelationItem[]; empty: string }) {
  return (
    <section className="ui-card ctl-rel">
      <h3 className="ctl-rel-title">
        {icon}
        {title}
      </h3>
      {items === undefined ? (
        <p className="ctl-links-empty">Loading...</p>
      ) : items.length === 0 ? (
        <p className="ctl-links-empty">{empty}</p>
      ) : (
        <ul>
          {items.map((item) => (
            <li key={item.key} className="ctl-pill" title={item.title}>
              {item.label}
            </li>
          ))}
        </ul>
      )}
    </section>
  );
}
