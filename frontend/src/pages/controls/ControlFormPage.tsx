import { useEffect, useMemo, useState } from 'react';
import type { FormEvent } from 'react';
import { useNavigate, useParams } from 'react-router-dom';
import { ApiError } from '../../api/client';
import type { Requirement } from '../../api/client';
import {
  CATEGORY_LABELS,
  FREQUENCY_LABELS,
  STATUS_LABELS,
  controlsApi,
  policyLabel,
} from '../../api/controls';
import type {
  ControlCategory,
  ControlInput,
  ControlStatus,
  PolicyOption,
  TestFrequency,
  UserOption,
} from '../../api/controls';
import Button from '../../components/Button';
import FormField from '../../components/FormField';
import { CheckIcon, SearchIcon } from '../../components/Icons';
import PageHeader from '../../components/PageHeader';
import BackLink from './BackLink';

interface FormState {
  code: string;
  name: string;
  category: ControlCategory | '';
  ownerId: string;
  description: string;
  status: ControlStatus;
  testFrequency: TestFrequency;
  requirementIds: number[];
  policyId: string;
}

const EMPTY: FormState = {
  code: '',
  name: '',
  category: '',
  ownerId: '',
  description: '',
  status: 'PLANNED',
  testFrequency: 'QUARTERLY',
  requirementIds: [],
  policyId: '',
};

type Errors = Partial<Record<'name' | 'category' | 'ownerId', string>>;

function validate(form: FormState): Errors {
  const errors: Errors = {};
  if (!form.name.trim()) errors.name = 'Enter a control name.';
  else if (form.name.trim().length > 150) errors.name = 'Use 150 characters or fewer.';
  if (!form.category) errors.category = 'Choose a category.';
  if (!form.ownerId) errors.ownerId = 'Choose an owner.';
  return errors;
}

export default function ControlFormPage() {
  const params = useParams();
  const editId = params.id ? Number(params.id) : null;
  const navigate = useNavigate();

  const [form, setForm] = useState<FormState>(EMPTY);
  const [initialPolicyId, setInitialPolicyId] = useState('');
  const [users, setUsers] = useState<UserOption[]>([]);
  const [requirements, setRequirements] = useState<Requirement[]>([]);
  const [policies, setPolicies] = useState<PolicyOption[]>([]);
  const [loading, setLoading] = useState(true);
  const [loadError, setLoadError] = useState<string | null>(null);
  const [errors, setErrors] = useState<Errors>({});
  const [submitError, setSubmitError] = useState<string | null>(null);
  const [saving, setSaving] = useState(false);
  const [reqQuery, setReqQuery] = useState('');

  useEffect(() => {
    let cancelled = false;
    const shared = Promise.all([controlsApi.users(), controlsApi.frameworkRequirements(), controlsApi.policies()]);
    const own =
      editId === null
        ? controlsApi.nextCode().then(({ code }) => ({ ...EMPTY, code }))
        : Promise.all([controlsApi.get(editId), controlsApi.requirements(editId), controlsApi.links(editId)]).then(
            ([c, linked, links]) => ({
              code: c.code,
              name: c.name,
              category: c.category,
              ownerId: c.ownerId === null ? '' : String(c.ownerId),
              description: c.description ?? '',
              status: c.status,
              testFrequency: c.testFrequency,
              requirementIds: linked.map((r) => r.id),
              policyId: links.policies[0] ? String(links.policies[0].id) : '',
            }),
          );
    Promise.all([shared, own])
      .then(([[u, r, p], initial]) => {
        if (cancelled) return;
        setUsers(u);
        setRequirements(r);
        setPolicies(p);
        setForm(initial);
        setInitialPolicyId(initial.policyId);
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
  }, [editId]);

  const shownRequirements = useMemo(() => {
    const q = reqQuery.trim().toLowerCase();
    if (!q) return requirements;
    return requirements.filter((r) => `${r.clauseRef} ${r.title}`.toLowerCase().includes(q));
  }, [requirements, reqQuery]);

  function set<K extends keyof FormState>(key: K, value: FormState[K]) {
    setForm((f) => ({ ...f, [key]: value }));
  }

  function toggleRequirement(id: number) {
    setForm((f) => ({
      ...f,
      requirementIds: f.requirementIds.includes(id)
        ? f.requirementIds.filter((r) => r !== id)
        : [...f.requirementIds, id],
    }));
  }

  async function handleSubmit(event: FormEvent) {
    event.preventDefault();
    const found = validate(form);
    setErrors(found);
    setSubmitError(null);
    if (Object.keys(found).length > 0) return;

    const input: ControlInput = {
      name: form.name.trim(),
      category: form.category as ControlCategory,
      status: form.status,
      ownerId: Number(form.ownerId),
      description: form.description.trim() || null,
      testFrequency: form.testFrequency,
    };
    setSaving(true);
    try {
      const saved =
        editId === null
          ? await controlsApi.create({ ...input, code: form.code })
          : await controlsApi.update(editId, input);
      await controlsApi.setRequirements(saved.id, form.requirementIds);
      if (form.policyId !== initialPolicyId) {
        await controlsApi.setPolicies(saved.id, form.policyId ? [Number(form.policyId)] : []);
      }
      navigate(`/controls/${saved.id}`);
    } catch (err) {
      setSubmitError(err instanceof ApiError ? err.message : 'Could not save the control.');
      setSaving(false);
    }
  }

  const isEdit = editId !== null;
  const cancelTo = isEdit ? `/controls/${editId}` : '/controls';

  if (loading) return <p className="muted">Loading form...</p>;
  if (loadError) {
    return (
      <>
        <BackLink />
        <div className="error" role="alert">
          {loadError}
        </div>
      </>
    );
  }

  return (
    <form onSubmit={handleSubmit} noValidate>
      <BackLink />
      <PageHeader
        title={isEdit ? `Edit ${form.code}` : 'New Control'}
        subtitle="Define a control and map it to the requirements it satisfies"
        actions={
          <>
            <Button variant="outline" onClick={() => navigate(cancelTo)} disabled={saving}>
              Cancel
            </Button>
            <Button type="submit" icon={<CheckIcon size={16} />} disabled={saving}>
              {saving ? 'Saving...' : isEdit ? 'Save changes' : 'Create control'}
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
          <h2 className="ctl-card-title">Control details</h2>
          <div className="ctl-form-grid">
            <FormField label="Control ID" value={form.code} readOnly hint={isEdit ? undefined : 'Auto-generated'} />
            <FormField
              label="Control name *"
              placeholder="e.g. Network segmentation"
              value={form.name}
              maxLength={150}
              error={errors.name}
              onChange={(e) => set('name', e.target.value)}
            />
            <FormField label="Category *" error={errors.category}>
              {(p) => (
                <select {...p} value={form.category} onChange={(e) => set('category', e.target.value as ControlCategory)}>
                  <option value="">Choose a category</option>
                  {(Object.keys(CATEGORY_LABELS) as ControlCategory[]).map((c) => (
                    <option key={c} value={c}>
                      {CATEGORY_LABELS[c]}
                    </option>
                  ))}
                </select>
              )}
            </FormField>
            <FormField
              label="Owner *"
              error={errors.ownerId}
              hint={users.length === 0 ? 'No active users yet.' : undefined}
            >
              {(p) => (
                <select {...p} value={form.ownerId} onChange={(e) => set('ownerId', e.target.value)}>
                  <option value="">Choose an owner</option>
                  {users.map((u) => (
                    <option key={u.id} value={u.id}>
                      {u.fullName}
                    </option>
                  ))}
                </select>
              )}
            </FormField>
            <div className="ctl-form-wide">
              <FormField label="Description">
                {(p) => (
                  <textarea
                    {...p}
                    rows={5}
                    maxLength={1000}
                    placeholder="Describe how this control is implemented and who operates it..."
                    value={form.description}
                    onChange={(e) => set('description', e.target.value)}
                  />
                )}
              </FormField>
            </div>
            <FormField label="Implementation status">
              {(p) => (
                <select {...p} value={form.status} onChange={(e) => set('status', e.target.value as ControlStatus)}>
                  {(Object.keys(STATUS_LABELS) as ControlStatus[]).map((s) => (
                    <option key={s} value={s}>
                      {STATUS_LABELS[s]}
                    </option>
                  ))}
                </select>
              )}
            </FormField>
            <FormField label="Test frequency">
              {(p) => (
                <select
                  {...p}
                  value={form.testFrequency}
                  onChange={(e) => set('testFrequency', e.target.value as TestFrequency)}
                >
                  {(Object.keys(FREQUENCY_LABELS) as TestFrequency[]).map((f) => (
                    <option key={f} value={f}>
                      {FREQUENCY_LABELS[f]}
                    </option>
                  ))}
                </select>
              )}
            </FormField>
          </div>
        </section>

        <section className="ui-card">
          <h2 className="ctl-card-title">Map to requirements</h2>
          <label className="ctl-search ctl-search-wide">
            <SearchIcon size={15} />
            <input
              type="search"
              placeholder="Search requirements..."
              aria-label="Search requirements"
              value={reqQuery}
              onChange={(e) => setReqQuery(e.target.value)}
            />
          </label>
          <p className="ctl-links-empty">{form.requirementIds.length} selected</p>
          <ul className="ctl-req-list">
            {shownRequirements.map((r) => {
              const checked = form.requirementIds.includes(r.id);
              return (
                <li key={r.id}>
                  <label className={checked ? 'ctl-req checked' : 'ctl-req'}>
                    <input type="checkbox" checked={checked} onChange={() => toggleRequirement(r.id)} />
                    <span>
                      <span className="ctl-req-ref">{r.clauseRef}</span>
                      <span className="ctl-req-title">{r.title}</span>
                    </span>
                  </label>
                </li>
              );
            })}
            {shownRequirements.length === 0 && <li className="ctl-links-empty">No requirements match.</li>}
          </ul>
          <div className="ctl-divider" />
          <FormField label="Linked policy">
            {(p) => (
              <select {...p} value={form.policyId} onChange={(e) => set('policyId', e.target.value)}>
                <option value="">No policy</option>
                {policies.map((pol) => (
                  <option key={pol.id} value={pol.id}>
                    {policyLabel(pol)}
                  </option>
                ))}
              </select>
            )}
          </FormField>
        </section>
      </div>
    </form>
  );
}
