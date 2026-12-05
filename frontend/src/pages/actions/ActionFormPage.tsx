import { useEffect, useState } from 'react';
import type { FormEvent } from 'react';
import { useNavigate, useSearchParams } from 'react-router-dom';
import { ApiError } from '../../api/client';
import { actionsApi, gapCode } from '../../api/actions';
import type { OpenGap } from '../../api/actions';
import { controlsApi } from '../../api/controls';
import type { UserOption } from '../../api/controls';
import Button from '../../components/Button';
import FormField from '../../components/FormField';
import { CheckIcon } from '../../components/Icons';
import PageHeader from '../../components/PageHeader';
import BackLink from '../controls/BackLink';

interface FormState {
  title: string;
  gapId: string;
  assigneeId: string;
  dueDate: string;
  description: string;
}

type Errors = Partial<Record<keyof FormState, string>>;

// Local yyyy-MM-dd, so the earliest allowed due date matches the user's calendar.
function today(): string {
  const d = new Date();
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`;
}

function validate(form: FormState): Errors {
  const errors: Errors = {};
  if (!form.title.trim()) errors.title = 'Enter an action title.';
  else if (form.title.trim().length > 150) errors.title = 'Use 150 characters or fewer.';
  if (!form.gapId) errors.gapId = 'Choose the gap this action closes.';
  if (!form.assigneeId) errors.assigneeId = 'Choose an owner.';
  if (!form.dueDate) errors.dueDate = 'Choose a due date.';
  else if (form.dueDate < today()) errors.dueDate = 'The due date cannot be in the past.';
  if (form.description.length > 500) errors.description = 'Use 500 characters or fewer.';
  return errors;
}

export default function ActionFormPage() {
  const navigate = useNavigate();
  const [params] = useSearchParams();
  const [form, setForm] = useState<FormState>({
    title: '',
    gapId: params.get('gapId') ?? '',
    assigneeId: '',
    dueDate: '',
    description: '',
  });
  const [gaps, setGaps] = useState<OpenGap[]>([]);
  const [users, setUsers] = useState<UserOption[]>([]);
  const [loading, setLoading] = useState(true);
  const [loadError, setLoadError] = useState<string | null>(null);
  const [errors, setErrors] = useState<Errors>({});
  const [submitError, setSubmitError] = useState<string | null>(null);
  const [saving, setSaving] = useState(false);

  useEffect(() => {
    let cancelled = false;
    Promise.all([actionsApi.openGaps(), controlsApi.users()])
      .then(([g, u]) => {
        if (cancelled) return;
        setGaps(g);
        setUsers(u);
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

  function set<K extends keyof FormState>(key: K, value: FormState[K]) {
    setForm((f) => ({ ...f, [key]: value }));
  }

  async function handleSubmit(event: FormEvent) {
    event.preventDefault();
    const found = validate(form);
    setErrors(found);
    setSubmitError(null);
    if (Object.keys(found).length > 0) return;

    setSaving(true);
    try {
      const { id } = await actionsApi.create({
        gapId: Number(form.gapId),
        title: form.title.trim(),
        description: form.description.trim() || null,
        assigneeId: Number(form.assigneeId),
        dueDate: form.dueDate,
      });
      navigate(`/actions/${id}`);
    } catch (err) {
      setSubmitError(err instanceof ApiError ? err.message : 'Could not create the action.');
      setSaving(false);
    }
  }

  const back = <BackLink to="/actions" label="Back to Actions" />;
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

  const gap = gaps.find((g) => String(g.id) === form.gapId) ?? null;

  return (
    <form onSubmit={handleSubmit} noValidate>
      {back}
      <PageHeader
        title="New Corrective Action"
        subtitle="Turn a compliance gap or finding into an assigned, tracked action"
        actions={
          <>
            <Button variant="outline" onClick={() => navigate('/actions')} disabled={saving}>
              Cancel
            </Button>
            <Button type="submit" icon={<CheckIcon size={16} />} disabled={saving}>
              {saving ? 'Creating...' : 'Create action'}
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
          <div className="ctl-form-grid">
            <div className="ctl-form-wide">
              <FormField
                label="Action title *"
                placeholder="e.g. Enforce MFA for admin accounts"
                value={form.title}
                maxLength={150}
                error={errors.title}
                onChange={(e) => set('title', e.target.value)}
              />
            </div>
            <FormField
              label="Linked gap *"
              error={errors.gapId}
              hint={gaps.length === 0 ? 'There are no open gaps.' : undefined}
            >
              {(p) => (
                <select {...p} value={form.gapId} onChange={(e) => set('gapId', e.target.value)}>
                  <option value="">Choose a gap</option>
                  {gaps.map((g) => (
                    <option key={g.id} value={g.id}>
                      {gapCode(g.id)} · {g.description}
                    </option>
                  ))}
                </select>
              )}
            </FormField>
            <FormField label="Owner *" error={errors.assigneeId}>
              {(p) => (
                <select {...p} value={form.assigneeId} onChange={(e) => set('assigneeId', e.target.value)}>
                  <option value="">Choose an owner</option>
                  {users.map((u) => (
                    <option key={u.id} value={u.id}>
                      {u.fullName}
                    </option>
                  ))}
                </select>
              )}
            </FormField>
            <FormField
              label="Due date *"
              type="date"
              min={today()}
              value={form.dueDate}
              error={errors.dueDate}
              onChange={(e) => set('dueDate', e.target.value)}
            />
            <div className="ctl-form-wide">
              <FormField label="Corrective action" error={errors.description}>
                {(p) => (
                  <textarea
                    {...p}
                    rows={5}
                    maxLength={500}
                    placeholder="Describe the steps to close the gap..."
                    value={form.description}
                    onChange={(e) => set('description', e.target.value)}
                  />
                )}
              </FormField>
            </div>
          </div>
        </section>

        <aside className="ui-card">
          <h3 className="ctl-links-title">Linked gap</h3>
          {gap ? (
            <>
              <span className="act-card-code">{gapCode(gap.id)}</span>
              <p className="ctl-description">{gap.description}</p>
            </>
          ) : (
            <p className="ctl-links-empty">Choose a gap to see its details.</p>
          )}
        </aside>
      </div>
    </form>
  );
}
