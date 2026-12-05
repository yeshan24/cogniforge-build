import { useEffect, useState } from 'react';
import type { FormEvent } from 'react';
import { useNavigate, useParams } from 'react-router-dom';
import { ApiError } from '../../api/client';
import { controlsApi } from '../../api/controls';
import type { Control, UserOption } from '../../api/controls';
import { POLICY_CATEGORIES, policiesApi, versionLabel } from '../../api/policies';
import type { PolicyDetail } from '../../api/policies';
import Button from '../../components/Button';
import FormField from '../../components/FormField';
import { CloseIcon, FileIcon, SendIcon } from '../../components/Icons';
import PageHeader from '../../components/PageHeader';
import BackLink from '../controls/BackLink';

interface FormState {
  fileName: string;
  title: string;
  category: string;
  version: string;
  ownerId: string;
  effectiveDate: string;
  expiryDate: string;
  changeNote: string;
}

type Errors = Partial<Record<keyof FormState, string>>;

function validate(form: FormState, isNewVersion: boolean): Errors {
  const errors: Errors = {};
  if (!isNewVersion) {
    if (!form.title.trim()) errors.title = 'Enter a title.';
    else if (form.title.trim().length > 150) errors.title = 'Use 150 characters or fewer.';
    if (!form.category) errors.category = 'Choose a category.';
  }
  if (!form.version.trim()) errors.version = 'Enter a version, e.g. 2.0.';
  else if (form.version.trim().length > 20) errors.version = 'Use 20 characters or fewer.';
  if (!form.effectiveDate) errors.effectiveDate = 'Choose the effective date.';
  if (!form.expiryDate) errors.expiryDate = 'Choose the expiry date.';
  else if (form.effectiveDate && form.expiryDate <= form.effectiveDate) {
    errors.expiryDate = 'The expiry date must be after the effective date.';
  }
  if (isNewVersion && !form.changeNote.trim()) errors.changeNote = 'Describe what changed.';
  else if (form.changeNote.length > 255) errors.changeNote = 'Use 255 characters or fewer.';
  if (form.fileName.length > 255) errors.fileName = 'The file name is too long.';
  return errors;
}

export default function PolicyFormPage() {
  const { id: idParam } = useParams();
  const policyId = idParam ? Number(idParam) : null;
  const isNewVersion = policyId !== null;
  const navigate = useNavigate();
  const [form, setForm] = useState<FormState>({
    fileName: '',
    title: '',
    category: '',
    version: isNewVersion ? '' : '1.0',
    ownerId: '',
    effectiveDate: '',
    expiryDate: '',
    changeNote: '',
  });
  const [policy, setPolicy] = useState<PolicyDetail | null>(null);
  const [users, setUsers] = useState<UserOption[]>([]);
  const [controls, setControls] = useState<Control[]>([]);
  const [linked, setLinked] = useState<number[]>([]);
  const [loading, setLoading] = useState(true);
  const [loadError, setLoadError] = useState<string | null>(null);
  const [errors, setErrors] = useState<Errors>({});
  const [submitError, setSubmitError] = useState<string | null>(null);
  const [saving, setSaving] = useState(false);
  // Set once the version is saved, so a retry after a later step fails does not create it twice.
  const [saved, setSaved] = useState<{ id: number; versionId: number } | null>(null);

  useEffect(() => {
    let cancelled = false;
    Promise.all([
      controlsApi.users(),
      controlsApi.list(),
      policyId !== null ? policiesApi.get(policyId) : Promise.resolve(null),
    ])
      .then(([u, c, p]) => {
        if (cancelled) return;
        setUsers(u);
        setControls(c);
        if (p) {
          setPolicy(p);
          // Start from the controls already linked; the detail endpoint returns codes.
          setLinked(c.filter((ctl) => p.controls.includes(ctl.code)).map((ctl) => ctl.id));
        }
      })
      .catch((err: unknown) => {
        if (!cancelled) setLoadError(err instanceof ApiError ? err.message : 'Could not load the form.');
      })
      .finally(() => {
        if (!cancelled) setLoading(false);
      });
    return () => {
      cancelled = true;
    };
  }, [policyId]);

  function set<K extends keyof FormState>(key: K, value: FormState[K]) {
    setForm((f) => ({ ...f, [key]: value }));
  }

  async function save(submit: boolean) {
    const found = validate(form, isNewVersion);
    setErrors(found);
    setSubmitError(null);
    if (Object.keys(found).length > 0) return;

    setSaving(true);
    const common = {
      version: form.version.trim(),
      changeNote: form.changeNote.trim(),
      effectiveDate: form.effectiveDate,
      expiryDate: form.expiryDate,
      fileName: form.fileName.trim() || null,
    };
    try {
      let target = saved;
      if (!target) {
        if (policyId !== null) {
          target = { id: policyId, versionId: (await policiesApi.addVersion(policyId, common)).id };
        } else {
          const { id: newId } = await policiesApi.create({
            ...common,
            title: form.title.trim(),
            category: form.category,
            ownerId: form.ownerId ? Number(form.ownerId) : null,
          });
          target = { id: newId, versionId: (await policiesApi.get(newId)).versions[0].id };
        }
        setSaved(target);
      }
      const { id, versionId } = target;
      await policiesApi.setControls(id, linked);
      if (submit) await policiesApi.submit(versionId);
      navigate(`/policies/${id}`);
    } catch (err) {
      setSubmitError(err instanceof ApiError ? err.message : 'Could not save the document.');
      setSaving(false);
    }
  }

  function handleSubmit(event: FormEvent) {
    event.preventDefault();
    void save(true);
  }

  const backTo = policyId !== null ? `/policies/${policyId}` : '/policies';
  const back = <BackLink to={backTo} label={policyId !== null ? 'Back to policy' : 'Back to Policies & Docs'} />;
  if (loading) return <p className="muted">Loading form...</p>;
  if (loadError) {
    return (
      <>
        {back}
        <div className="error" role="alert">
          {loadError}
        </div>
      </>
    );
  }

  const unlinked = controls.filter((c) => !linked.includes(c.id));
  const latest = policy?.versions[0];

  return (
    <form onSubmit={handleSubmit} noValidate>
      {back}
      <PageHeader
        title={isNewVersion ? 'Upload New Version' : 'Upload Document'}
        subtitle={
          isNewVersion && policy
            ? `${policy.title} · ${policy.category}${latest ? ` · current ${versionLabel(latest.version)}` : ''}`
            : 'Add a new policy or supporting document and send it for approval'
        }
        actions={
          <>
            <Button variant="outline" onClick={() => navigate(backTo)} disabled={saving}>
              Cancel
            </Button>
            <Button variant="outline" onClick={() => void save(false)} disabled={saving}>
              Save draft
            </Button>
            <Button type="submit" icon={<SendIcon size={16} />} disabled={saving}>
              {saving ? 'Saving...' : 'Submit for approval'}
            </Button>
          </>
        }
      />

      {submitError && (
        <div className="error" role="alert">
          {submitError}
        </div>
      )}

      <div className="ctl-form">
        <section className="ui-card">
          <label className="pol-drop">
            <span className="pol-drop-icon">
              <FileIcon size={20} />
            </span>
            <span className="pol-drop-text">
              <strong>{form.fileName || 'Choose a file'}</strong>
              <span>Only the file name is recorded. File storage is not available yet.</span>
            </span>
            <input
              type="file"
              className="pol-drop-input"
              aria-label="Document file"
              onChange={(e) => set('fileName', e.target.files?.[0]?.name ?? '')}
            />
          </label>
          {errors.fileName && <span className="ui-field-error">{errors.fileName}</span>}

          <div className="ctl-form-grid">
            {!isNewVersion && (
              <>
                <FormField
                  label="Title *"
                  placeholder="e.g. Incident Response Plan"
                  value={form.title}
                  maxLength={150}
                  error={errors.title}
                  onChange={(e) => set('title', e.target.value)}
                />
                <FormField label="Category *" error={errors.category}>
                  {(p) => (
                    <select {...p} value={form.category} onChange={(e) => set('category', e.target.value)}>
                      <option value="">Choose a category</option>
                      {POLICY_CATEGORIES.map((c) => (
                        <option key={c} value={c}>
                          {c}
                        </option>
                      ))}
                    </select>
                  )}
                </FormField>
              </>
            )}
            <FormField
              label="Version *"
              placeholder="e.g. 2.0"
              value={form.version}
              maxLength={20}
              error={errors.version}
              onChange={(e) => set('version', e.target.value)}
            />
            {!isNewVersion ? (
              <FormField label="Owner" hint="Defaults to you." error={errors.ownerId}>
                {(p) => (
                  <select {...p} value={form.ownerId} onChange={(e) => set('ownerId', e.target.value)}>
                    <option value="">Me</option>
                    {users.map((u) => (
                      <option key={u.id} value={u.id}>
                        {u.fullName}
                      </option>
                    ))}
                  </select>
                )}
              </FormField>
            ) : (
              <FormField label="Owner" value={policy?.owner ?? ''} readOnly />
            )}
            <FormField
              label="Effective date *"
              type="date"
              value={form.effectiveDate}
              error={errors.effectiveDate}
              onChange={(e) => set('effectiveDate', e.target.value)}
            />
            <FormField
              label="Expiry date *"
              type="date"
              min={form.effectiveDate || undefined}
              value={form.expiryDate}
              error={errors.expiryDate}
              onChange={(e) => set('expiryDate', e.target.value)}
            />
            <div className="ctl-form-wide">
              <FormField label={isNewVersion ? 'Change note *' : 'Change note'} error={errors.changeNote}>
                {(p) => (
                  <textarea
                    {...p}
                    rows={4}
                    maxLength={255}
                    placeholder={isNewVersion ? 'What changed in this version?' : 'Initial draft'}
                    value={form.changeNote}
                    onChange={(e) => set('changeNote', e.target.value)}
                  />
                )}
              </FormField>
            </div>
          </div>
        </section>

        <aside className="ui-card">
          <h2 className="ctl-card-title">Link to controls</h2>
          <div className="pol-tags">
            {linked.length === 0 && <p className="ctl-links-empty">No controls linked.</p>}
            {linked.map((cid) => {
              const c = controls.find((ctl) => ctl.id === cid);
              return (
                <span key={cid} className="pol-tag pol-tag-active">
                  {c?.code ?? cid}
                  <button
                    type="button"
                    className="pol-tag-remove"
                    aria-label={`Remove ${c?.code ?? cid}`}
                    onClick={() => setLinked((l) => l.filter((x) => x !== cid))}
                  >
                    <CloseIcon size={12} />
                  </button>
                </span>
              );
            })}
          </div>
          {unlinked.length > 0 && (
            <select
              className="ctl-select pol-add-control"
              aria-label="Add a control"
              value=""
              onChange={(e) => e.target.value && setLinked((l) => [...l, Number(e.target.value)])}
            >
              <option value="">+ Add control</option>
              {unlinked.map((c) => (
                <option key={c.id} value={c.id}>
                  {c.code} · {c.name}
                </option>
              ))}
            </select>
          )}
        </aside>
      </div>
    </form>
  );
}
