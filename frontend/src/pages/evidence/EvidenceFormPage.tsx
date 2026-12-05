import { useEffect, useState } from 'react';
import type { FormEvent } from 'react';
import { useLocation, useNavigate } from 'react-router-dom';
import { ApiError } from '../../api/client';
import { controlsApi, policyLabel } from '../../api/controls';
import type { Control, LinkedRequirement, PolicyOption } from '../../api/controls';
import { EVIDENCE_TYPES, EVIDENCE_TYPE_LABELS, evidenceApi, fileProblem, isoDate } from '../../api/evidence';
import type { EvidenceType } from '../../api/evidence';
import Button from '../../components/Button';
import FormField from '../../components/FormField';
import { LinkIcon, SendIcon } from '../../components/Icons';
import PageHeader from '../../components/PageHeader';
import BackLink from '../controls/BackLink';
import EvidenceDropZone from './EvidenceDropZone';

interface FormState {
  title: string;
  evidenceType: EvidenceType;
  controlId: string;
  policyId: string;
  collectedOn: string;
  validUntil: string;
  notes: string;
}

type Errors = Partial<Record<keyof FormState | 'file', string>>;

function validate(form: FormState, file: File | null): Errors {
  const errors: Errors = {};
  if (!file) errors.file = 'Choose the evidence file.';
  else {
    const problem = fileProblem(file);
    if (problem) errors.file = problem;
  }
  if (!form.title.trim()) errors.title = 'Enter a title.';
  else if (form.title.trim().length > 150) errors.title = 'Use 150 characters or fewer.';
  if (!form.controlId) errors.controlId = 'Choose the control this evidence supports.';
  if (!form.collectedOn) errors.collectedOn = 'Choose the collection date.';
  if (!form.validUntil) errors.validUntil = 'Choose the valid-until date.';
  else if (form.collectedOn && form.validUntil < form.collectedOn) {
    errors.validUntil = 'Valid until cannot be before the collection date.';
  }
  if (form.notes.length > 1000) errors.notes = 'Use 1000 characters or fewer.';
  return errors;
}

export default function EvidenceFormPage() {
  const navigate = useNavigate();
  const location = useLocation();
  // A file picked on the list page arrives in the router state.
  const [file, setFile] = useState<File | null>(() => {
    const state = location.state as { file?: unknown } | null;
    return state?.file instanceof File ? state.file : null;
  });
  const [form, setForm] = useState<FormState>({
    title: '',
    evidenceType: 'REVIEW',
    controlId: '',
    policyId: '',
    collectedOn: isoDate(),
    validUntil: isoDate(1),
    notes: '',
  });
  const [controls, setControls] = useState<Control[]>([]);
  const [policies, setPolicies] = useState<PolicyOption[]>([]);
  const [requirements, setRequirements] = useState<LinkedRequirement[]>([]);
  const [loading, setLoading] = useState(true);
  const [loadError, setLoadError] = useState<string | null>(null);
  const [errors, setErrors] = useState<Errors>({});
  const [submitError, setSubmitError] = useState<string | null>(null);
  const [saving, setSaving] = useState(false);
  // Set once the record is created, so a retry after a failed upload does not create it twice.
  const [savedId, setSavedId] = useState<number | null>(null);

  useEffect(() => {
    let cancelled = false;
    Promise.all([controlsApi.list(), controlsApi.policies()])
      .then(([c, p]) => {
        if (cancelled) return;
        setControls(c);
        setPolicies(p);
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
  }, []);

  // The requirements the chosen control maps to, for the "This evidence supports" card.
  useEffect(() => {
    if (!form.controlId) return;
    let cancelled = false;
    controlsApi
      .requirements(Number(form.controlId))
      .then((r) => {
        if (!cancelled) setRequirements(r);
      })
      .catch(() => {
        if (!cancelled) setRequirements([]);
      });
    return () => {
      cancelled = true;
    };
  }, [form.controlId]);

  function set<K extends keyof FormState>(key: K, value: FormState[K]) {
    setForm((f) => ({ ...f, [key]: value }));
  }

  function chooseFile(f: File) {
    setFile(f);
    setErrors((e) => ({ ...e, file: fileProblem(f) ?? undefined }));
    // Suggest a title from the file name when none is typed yet.
    if (!form.title.trim()) set('title', f.name.replace(/\.[^.]+$/, '').replace(/[_-]+/g, ' ').slice(0, 150));
  }

  async function handleSubmit(event: FormEvent) {
    event.preventDefault();
    const found = validate(form, file);
    setErrors(found);
    setSubmitError(null);
    if (Object.keys(found).length > 0 || !file) return;

    setSaving(true);
    try {
      let id = savedId;
      if (id === null) {
        id = (
          await evidenceApi.submit({
            controlId: Number(form.controlId),
            title: form.title.trim(),
            evidenceType: form.evidenceType,
            collectedOn: form.collectedOn,
            validUntil: form.validUntil,
            policyId: form.policyId ? Number(form.policyId) : null,
            notes: form.notes.trim() || null,
          })
        ).id;
        setSavedId(id);
      }
      await evidenceApi.uploadFile(id, file);
      navigate(`/evidence/${id}`);
    } catch (err) {
      setSubmitError(err instanceof ApiError ? err.message : 'Could not submit the evidence.');
      setSaving(false);
    }
  }

  const back = <BackLink to="/evidence" label="Back to Evidence" />;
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

  const shownRequirements = form.controlId ? requirements : [];

  return (
    <form onSubmit={handleSubmit} noValidate>
      {back}
      <PageHeader
        title="Upload Evidence"
        subtitle="Attach proof of implementation and link it to a control"
        actions={
          <>
            <Button variant="outline" onClick={() => navigate(savedId !== null ? `/evidence/${savedId}` : '/evidence')} disabled={saving}>
              Cancel
            </Button>
            <Button type="submit" icon={<SendIcon size={16} />} disabled={saving}>
              {saving ? 'Submitting...' : 'Submit for review'}
            </Button>
          </>
        }
      />

      {submitError && (
        <div className="error" role="alert">
          {submitError}
          {savedId !== null && ' The evidence record was saved; submit again to retry the file upload.'}
        </div>
      )}

      <div className="ctl-form evd-form">
        <section className="ui-card">
          <EvidenceDropZone onFile={chooseFile} chosen={file?.name ?? null} invalid={Boolean(errors.file)} />
          {errors.file && <span className="ui-field-error evd-drop-error">{errors.file}</span>}

          <div className="ctl-form-grid">
            <FormField
              label="Evidence title *"
              placeholder="e.g. Firewall rule review – Q3"
              value={form.title}
              maxLength={150}
              error={errors.title}
              onChange={(e) => set('title', e.target.value)}
            />
            <FormField label="Evidence type">
              {(p) => (
                <select {...p} value={form.evidenceType} onChange={(e) => set('evidenceType', e.target.value as EvidenceType)}>
                  {EVIDENCE_TYPES.map((t) => (
                    <option key={t} value={t}>
                      {EVIDENCE_TYPE_LABELS[t]}
                    </option>
                  ))}
                </select>
              )}
            </FormField>
            <FormField label="Linked control *" error={errors.controlId}>
              {(p) => (
                <select {...p} value={form.controlId} onChange={(e) => set('controlId', e.target.value)}>
                  <option value="">Choose a control</option>
                  {controls.map((c) => (
                    <option key={c.id} value={c.id}>
                      {c.code} · {c.name}
                    </option>
                  ))}
                </select>
              )}
            </FormField>
            <FormField label="Linked policy">
              {(p) => (
                <select {...p} value={form.policyId} onChange={(e) => set('policyId', e.target.value)}>
                  <option value="">None</option>
                  {policies.map((pol) => (
                    <option key={pol.id} value={pol.id}>
                      {policyLabel(pol)}
                    </option>
                  ))}
                </select>
              )}
            </FormField>
            <FormField
              label="Collection date *"
              type="date"
              value={form.collectedOn}
              error={errors.collectedOn}
              onChange={(e) => set('collectedOn', e.target.value)}
            />
            <FormField
              label="Valid until *"
              type="date"
              min={form.collectedOn || undefined}
              value={form.validUntil}
              error={errors.validUntil}
              onChange={(e) => set('validUntil', e.target.value)}
            />
            <div className="ctl-form-wide">
              <FormField label="Notes" error={errors.notes}>
                {(p) => (
                  <textarea
                    {...p}
                    rows={3}
                    maxLength={1000}
                    placeholder="Optional context for the reviewer..."
                    value={form.notes}
                    onChange={(e) => set('notes', e.target.value)}
                  />
                )}
              </FormField>
            </div>
          </div>
        </section>

        <div className="ctl-detail-side">
          <section className="ui-card">
            <h2 className="ctl-card-title">This evidence supports</h2>
            {shownRequirements.length === 0 ? (
              <p className="ctl-links-empty">
                {form.controlId ? 'This control is not mapped to any requirement yet.' : 'Choose a control to see the requirements it covers.'}
              </p>
            ) : (
              <ul className="evd-supports">
                {shownRequirements.map((r) => (
                  <li key={r.id} className="ctl-link-row">
                    <LinkIcon size={14} />
                    <span className="ctl-link-label">
                      {r.clauseRef} {r.title}
                    </span>
                  </li>
                ))}
              </ul>
            )}
          </section>

          <section className="ui-card">
            <h2 className="ctl-card-title">Review workflow</h2>
            <p className="evd-workflow-note">
              An Internal Assessor or Security Manager approves or rejects this evidence. You cannot review evidence you
              submitted.
            </p>
          </section>
        </div>
      </div>
    </form>
  );
}
