import { useEffect, useMemo, useState } from 'react';
import { useSearchParams } from 'react-router-dom';
import { ApiError } from '../api/client';
import type { Framework, Requirement } from '../api/client';
import { formatDate } from '../api/actions';
import { complianceApi, frameworkLabel, requirementDomain } from '../api/compliance';
import { chooseFramework, notifyFrameworksChanged } from '../api/frameworkChoice';
import { useAuth } from '../auth/AuthContext';
import { canWriteFrameworks } from '../auth/roles';
import Button from '../components/Button';
import DataTable from '../components/DataTable';
import type { Column } from '../components/DataTable';
import { EditIcon, PlusIcon, ShieldIcon, UploadIcon } from '../components/Icons';
import PageHeader from '../components/PageHeader';
import StatusBadge from '../components/StatusBadge';
import { ArchiveModal, FrameworkFormModal, ImportModal, RequirementModal } from './frameworks/FrameworkModals';

type Dialog = 'add' | 'edit' | 'archive' | 'requirement' | 'import' | null;

interface Loaded<T> {
  key: string;
  data: T;
  error: string | null;
}

const errorText = (err: unknown, fallback: string) => (err instanceof ApiError && err.message ? err.message : fallback);

export default function FrameworksPage() {
  const { role } = useAuth();
  const canWrite = canWriteFrameworks(role);
  const [params, setParams] = useSearchParams();

  const [frameworks, setFrameworks] = useState<Framework[] | null>(null);
  const [listError, setListError] = useState<string | null>(null);
  const [showArchived, setShowArchived] = useState(false);
  const [selected, setSelected] = useState<string | null>(null);
  const [requirements, setRequirements] = useState<Loaded<Requirement[]> | null>(null);
  const [dialog, setDialog] = useState<Dialog>(canWrite && params.get('add') === '1' ? 'add' : null);
  const [notice, setNotice] = useState<{ tone: 'success' | 'error'; text: string } | null>(null);
  // Bumped after a change so the list and the open framework's requirements load again.
  const [version, setVersion] = useState(0);

  useEffect(() => {
    let cancelled = false;
    complianceApi.frameworks(true).then(
      (rows) => {
        if (cancelled) return;
        setFrameworks(rows);
        setListError(null);
        setSelected((current) => current ?? rows.find((f) => !f.archived)?.code ?? null);
      },
      (err: unknown) => !cancelled && setListError(errorText(err, 'Could not load frameworks.')),
    );
    return () => {
      cancelled = true;
    };
  }, [version]);

  useEffect(() => {
    if (!selected) return;
    let cancelled = false;
    const key = `${selected}|${version}`;
    complianceApi.frameworkRequirements(selected).then(
      (data) => !cancelled && setRequirements({ key, data, error: null }),
      (err: unknown) =>
        !cancelled && setRequirements({ key, data: [], error: errorText(err, 'Could not load requirements.') }),
    );
    return () => {
      cancelled = true;
    };
  }, [selected, version]);

  const visible = useMemo(
    () => (frameworks ?? []).filter((f) => showArchived || !f.archived),
    [frameworks, showArchived],
  );
  const archivedCount = (frameworks ?? []).filter((f) => f.archived).length;
  const framework = frameworks?.find((f) => f.code === selected) ?? null;
  const current = requirements && requirements.key === `${selected}|${version}` ? requirements : null;
  const editable = Boolean(canWrite && framework?.custom && !framework.archived);

  function closeDialog() {
    setDialog(null);
    if (params.has('add')) setParams({}, { replace: true });
  }

  function changed(text: string, tone: 'success' | 'error' = 'success') {
    setNotice({ tone, text });
    setVersion((v) => v + 1);
    notifyFrameworksChanged();
  }

  const columns: Column<Requirement>[] = [
    { key: 'id', header: 'ID', width: '120px', render: (r) => <span className="fw-ref">{r.clauseRef}</span> },
    {
      key: 'title',
      header: 'Requirement',
      render: (r) => (
        <span className="fw-req">
          <span className="cmp-cell-text">{r.title}</span>
          {r.description && <span className="fw-req-desc">{r.description}</span>}
        </span>
      ),
    },
    {
      key: 'domain',
      header: framework?.code === 'NIST_CSF' ? 'Function · Category' : 'Domain',
      width: '260px',
      render: (r) => {
        const domain = requirementDomain(r).label;
        return (
          <span className="fw-req">
            <span>{domain}</span>
            {r.sectionRef && (
              <span className="fw-req-desc">
                {r.sectionRef} {r.sectionName}
              </span>
            )}
          </span>
        );
      },
    },
  ];

  return (
    <>
      <PageHeader
        title="Frameworks"
        subtitle="Built-in standards and your own frameworks, with their requirements"
        actions={
          canWrite && (
            <Button icon={<PlusIcon size={16} />} onClick={() => setDialog('add')}>
              Add framework
            </Button>
          )
        }
      />

      {notice && (
        <div className={notice.tone === 'success' ? 'success' : 'error'} role={notice.tone === 'error' ? 'alert' : 'status'}>
          {notice.text}
        </div>
      )}
      {listError && (
        <div className="error" role="alert">
          {listError}
        </div>
      )}
      {!frameworks && !listError && <p className="muted">Loading frameworks...</p>}

      {archivedCount > 0 && (
        <label className="fw-toggle">
          <input type="checkbox" checked={showArchived} onChange={(e) => setShowArchived(e.target.checked)} />
          Show archived ({archivedCount})
        </label>
      )}

      {visible.length > 0 && (
        <div className="fw-grid">
          {visible.map((f) => {
            const isSelected = f.code === selected;
            return (
              <article
                key={f.code}
                className={['ui-card', 'fw-card', isSelected && 'fw-card-selected', f.archived && 'fw-card-archived']
                  .filter(Boolean)
                  .join(' ')}
              >
                <div className="fw-card-head">
                  <span className="fw-icon">
                    <ShieldIcon size={22} />
                  </span>
                  <div className="fw-card-title">
                    <h3 className="fw-name">{frameworkLabel(f)}</h3>
                    <span className="fw-full-name">{f.name}</span>
                  </div>
                  <StatusBadge tone={f.archived ? 'neutral' : f.custom ? 'success' : 'info'}>
                    {f.archived ? 'Archived' : f.custom ? 'Custom' : 'Built-in'}
                  </StatusBadge>
                </div>
                {f.description && <p className="fw-desc">{f.description}</p>}
                <dl className="fw-facts">
                  <div>
                    <dt>Code</dt>
                    <dd>{f.code}</dd>
                  </div>
                  <div>
                    <dt>Requirements</dt>
                    <dd>{f.clauseCount}</dd>
                  </div>
                  <div>
                    <dt>{f.custom ? 'Added' : 'Source'}</dt>
                    <dd>{f.custom ? formatDate(f.createdAt) : 'Read-only, seeded'}</dd>
                  </div>
                </dl>
                <div className="fw-card-actions">
                  <Button
                    variant={isSelected ? 'primary' : 'outline'}
                    aria-pressed={isSelected}
                    onClick={() => {
                      setSelected(f.code);
                      if (!f.archived) chooseFramework(f.code);
                    }}
                  >
                    {isSelected ? 'Showing requirements' : 'View requirements'}
                  </Button>
                  {canWrite && f.custom && !f.archived && (
                    <>
                      <Button
                        variant="ghost"
                        icon={<EditIcon size={15} />}
                        onClick={() => {
                          setSelected(f.code);
                          setDialog('edit');
                        }}
                      >
                        Edit
                      </Button>
                      <Button
                        variant="ghost"
                        className="fw-archive-btn"
                        onClick={() => {
                          setSelected(f.code);
                          setDialog('archive');
                        }}
                      >
                        Archive
                      </Button>
                    </>
                  )}
                </div>
              </article>
            );
          })}
        </div>
      )}

      {framework && (
        <>
          <div className="fw-section-head">
            <h2 className="ui-section-title">
              Requirements · {frameworkLabel(framework)}
              {current && !current.error && <span className="fw-count">{current.data.length}</span>}
            </h2>
            {editable && (
              <div className="fw-section-actions">
                <Button variant="outline" icon={<UploadIcon size={15} />} onClick={() => setDialog('import')}>
                  Import CSV
                </Button>
                <Button icon={<PlusIcon size={15} />} onClick={() => setDialog('requirement')}>
                  Add requirement
                </Button>
              </div>
            )}
          </div>
          {!framework.custom && (
            <p className="fw-note">
              Built-in framework: its requirements come from the published standard and cannot be changed.
            </p>
          )}
          <DataTable
            columns={columns}
            rows={current?.data ?? []}
            rowKey={(r) => String(r.id)}
            loading={!current}
            error={current?.error}
            label={`Requirements of ${frameworkLabel(framework)}`}
            emptyText={editable ? 'No requirements yet. Add one, or import a CSV file.' : 'No requirements.'}
          />
        </>
      )}

      {dialog === 'add' && (
        <FrameworkFormModal
          open
          onClose={closeDialog}
          onSaved={(saved, importError, imported) => {
            closeDialog();
            setSelected(saved.code);
            chooseFramework(saved.code);
            changed(
              importError
                ? `${frameworkLabel(saved)} was added, but its CSV was not imported. ${importError}`
                : `${frameworkLabel(saved)} was added${imported ? ` with ${imported} requirements` : ''}.`,
              importError ? 'error' : 'success',
            );
          }}
        />
      )}
      {dialog === 'edit' && framework && (
        <FrameworkFormModal
          open
          framework={framework}
          onClose={closeDialog}
          onSaved={(saved) => {
            closeDialog();
            changed(`${frameworkLabel(saved)} was updated.`);
          }}
        />
      )}
      {dialog === 'archive' && framework && (
        <ArchiveModal
          open
          framework={framework}
          onClose={closeDialog}
          onArchived={() => {
            closeDialog();
            changed(`${frameworkLabel(framework)} was archived.`);
          }}
        />
      )}
      {dialog === 'requirement' && framework && (
        <RequirementModal
          open
          framework={framework}
          onClose={closeDialog}
          onAdded={(r) => {
            closeDialog();
            changed(`Requirement ${r.clauseRef} was added.`);
          }}
        />
      )}
      {dialog === 'import' && framework && (
        <ImportModal
          open
          framework={framework}
          onClose={closeDialog}
          onImported={(count) => {
            closeDialog();
            changed(`${count} requirement${count === 1 ? ' was' : 's were'} imported into ${frameworkLabel(framework)}.`);
          }}
        />
      )}
    </>
  );
}
