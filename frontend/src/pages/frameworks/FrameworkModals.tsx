import { useState } from 'react';
import type { DragEvent, FormEvent } from 'react';
import { ApiError } from '../../api/client';
import type { Framework, Requirement } from '../../api/client';
import { complianceApi, frameworkLabel } from '../../api/compliance';
import Button from '../../components/Button';
import FormField from '../../components/FormField';
import { DownloadIcon, UploadIcon } from '../../components/Icons';
import Modal from '../../components/Modal';

// Must match FrameworkService on the server; the server checks everything again.
export const CSV_MAX_BYTES = 256 * 1024;
export const CSV_MAX_ROWS = 1000;
const CODE_PATTERN = /^[A-Z0-9][A-Z0-9_-]{1,29}$/;
const TEMPLATE =
  'id,title,description,domain\r\n' +
  'AC-01,Access to systems is approved before it is granted,Approval is recorded in the ticketing system,Access control\r\n' +
  'AC-02,Access rights are reviewed every quarter,,Access control\r\n';
export const TEMPLATE_HREF = `data:text/csv;charset=utf-8,${encodeURIComponent(TEMPLATE)}`;

const errorText = (err: unknown, fallback: string) => (err instanceof ApiError && err.message ? err.message : fallback);

// Checks what the browser can see before uploading: type and size. Returns a message or null.
function checkCsv(file: File): string | null {
  if (!/\.csv$/i.test(file.name)) return 'Choose a .csv file.';
  if (file.size === 0) return 'The file is empty.';
  if (file.size > CSV_MAX_BYTES) return 'The file is larger than 256 KB.';
  return null;
}

interface CsvDropZoneProps {
  file: File | null;
  error: string | null;
  onFile: (file: File) => void;
}

function CsvDropZone({ file, error, onFile }: CsvDropZoneProps) {
  const [over, setOver] = useState(false);
  const classes = ['evd-drop', 'evd-drop-tall', 'fw-drop', over && 'evd-drop-over', error && 'evd-drop-invalid']
    .filter(Boolean)
    .join(' ');
  return (
    <>
      <label
        className={classes}
        onDragOver={(e) => {
          e.preventDefault();
          setOver(true);
        }}
        onDragLeave={() => setOver(false)}
        onDrop={(e: DragEvent<HTMLLabelElement>) => {
          e.preventDefault();
          setOver(false);
          const dropped = e.dataTransfer.files[0];
          if (dropped) onFile(dropped);
        }}
      >
        <span className="evd-drop-icon">
          <UploadIcon size={20} />
        </span>
        <span className="evd-drop-text">
          <strong>{file ? file.name : 'Drag & drop a CSV file, or browse'}</strong>
          <span>
            {file
              ? 'Click or drop another file to change it'
              : `Columns: id, title, description, domain · up to ${CSV_MAX_ROWS.toLocaleString()} rows · 256 KB`}
          </span>
        </span>
        <input
          type="file"
          className="pol-drop-input"
          accept=".csv,text/csv"
          aria-label="Requirements CSV file"
          onChange={(e) => {
            const chosen = e.target.files?.[0];
            if (chosen) onFile(chosen);
            e.target.value = '';
          }}
        />
      </label>
      {error && (
        <p className="ui-field-error fw-drop-error" role="alert">
          {error}
        </p>
      )}
      <p className="fw-csv-help">
        <strong>id</strong> and <strong>title</strong> are required; <strong>description</strong> and{' '}
        <strong>domain</strong> are optional. ids must be unique. One bad row rejects the whole file.{' '}
        <a href={TEMPLATE_HREF} download="framework-requirements-template.csv" className="fw-link">
          <DownloadIcon size={14} /> Download template
        </a>
      </p>
    </>
  );
}

// ---- Add or edit a framework ----

interface FrameworkFormModalProps {
  open: boolean;
  /** Edit this framework; omit to add a new one. */
  framework?: Framework | null;
  onClose: () => void;
  /** importError is set when the framework was saved but its CSV was refused. */
  onSaved: (framework: Framework, importError: string | null, imported: number) => void;
}

interface FieldErrors {
  code?: string;
  name?: string;
  version?: string;
  description?: string;
}

export function FrameworkFormModal({ open, framework, onClose, onSaved }: FrameworkFormModalProps) {
  const editing = Boolean(framework);
  const [code, setCode] = useState(framework?.code ?? '');
  const [name, setName] = useState(framework?.name ?? '');
  const [version, setVersion] = useState(framework?.version ?? '');
  const [description, setDescription] = useState(framework?.description ?? '');
  const [file, setFile] = useState<File | null>(null);
  const [fileError, setFileError] = useState<string | null>(null);
  const [errors, setErrors] = useState<FieldErrors>({});
  const [formError, setFormError] = useState<string | null>(null);
  const [saving, setSaving] = useState(false);

  function validate(): FieldErrors {
    const next: FieldErrors = {};
    if (!editing && !CODE_PATTERN.test(code.trim())) {
      next.code = '2 to 30 characters: capital letters, digits, - or _.';
    }
    if (!name.trim()) next.name = 'Enter a name.';
    if (!version.trim()) next.version = 'Enter a version.';
    if (description.trim().length > 1000) next.description = 'Keep it under 1,000 characters.';
    return next;
  }

  async function submit(event: FormEvent) {
    event.preventDefault();
    const found = validate();
    setErrors(found);
    if (Object.keys(found).length > 0 || fileError) return;
    setSaving(true);
    setFormError(null);
    const input = { code: code.trim(), name: name.trim(), version: version.trim(), description: description.trim() };
    let saved: Framework;
    try {
      saved = framework
        ? await complianceApi.updateFramework(framework.code, input)
        : await complianceApi.createFramework(input);
    } catch (err) {
      setFormError(errorText(err, 'Could not save the framework.'));
      setSaving(false);
      return;
    }
    if (!file) {
      onSaved(saved, null, 0);
      return;
    }
    try {
      const { imported } = await complianceApi.importRequirements(saved.code, file);
      onSaved({ ...saved, clauseCount: saved.clauseCount + imported }, null, imported);
    } catch (err) {
      onSaved(saved, errorText(err, 'The CSV could not be imported.'), 0);
    }
  }

  return (
    <Modal
      open={open}
      title={editing ? `Edit ${framework ? frameworkLabel(framework) : 'framework'}` : 'Add framework'}
      onClose={onClose}
      footer={
        <>
          <Button variant="outline" onClick={onClose}>
            Cancel
          </Button>
          <Button type="submit" form="framework-form" disabled={saving}>
            {saving ? 'Saving...' : editing ? 'Save changes' : file ? 'Add framework and import' : 'Add framework'}
          </Button>
        </>
      }
    >
      <form id="framework-form" onSubmit={submit} noValidate>
        {formError && (
          <div className="error" role="alert">
            {formError}
          </div>
        )}
        <div className="ctl-form-grid">
          <FormField
            label="Code *"
            value={code}
            maxLength={30}
            placeholder="e.g. SOC2"
            readOnly={editing}
            hint={editing ? 'The code cannot be changed.' : 'Short id used in links and reports.'}
            error={errors.code}
            onChange={(e) => setCode(e.target.value.toUpperCase().replace(/\s+/g, '_'))}
            autoFocus={!editing}
          />
          <FormField
            label="Version *"
            value={version}
            maxLength={30}
            placeholder="e.g. 2017"
            error={errors.version}
            onChange={(e) => setVersion(e.target.value)}
          />
        </div>
        <FormField
          label="Name *"
          value={name}
          maxLength={150}
          placeholder="e.g. SOC 2 Trust Services Criteria"
          error={errors.name}
          onChange={(e) => setName(e.target.value)}
          autoFocus={editing}
        />
        <FormField label="Description" error={errors.description} hint="Optional. Up to 1,000 characters.">
          {(props) => (
            <textarea
              {...props}
              rows={3}
              maxLength={1000}
              value={description}
              onChange={(e) => setDescription(e.target.value)}
            />
          )}
        </FormField>
        {!editing && (
          <div className="ui-field">
            <span className="fw-label">Import requirements (optional)</span>
            <CsvDropZone
              file={file}
              error={fileError}
              onFile={(chosen) => {
                setFileError(checkCsv(chosen));
                setFile(chosen);
              }}
            />
          </div>
        )}
      </form>
    </Modal>
  );
}

// ---- Add one requirement ----

interface RequirementModalProps {
  open: boolean;
  framework: Framework;
  onClose: () => void;
  onAdded: (requirement: Requirement) => void;
}

export function RequirementModal({ open, framework, onClose, onAdded }: RequirementModalProps) {
  const [clauseRef, setClauseRef] = useState('');
  const [title, setTitle] = useState('');
  const [domain, setDomain] = useState('');
  const [description, setDescription] = useState('');
  const [errors, setErrors] = useState<{ clauseRef?: string; title?: string }>({});
  const [formError, setFormError] = useState<string | null>(null);
  const [saving, setSaving] = useState(false);

  async function submit(event: FormEvent) {
    event.preventDefault();
    const next: { clauseRef?: string; title?: string } = {};
    if (!/^[A-Za-z0-9][A-Za-z0-9._-]{0,29}$/.test(clauseRef.trim())) {
      next.clauseRef = 'Up to 30 letters, digits, ".", "-" or "_".';
    }
    if (!title.trim()) next.title = 'Enter the requirement.';
    setErrors(next);
    if (Object.keys(next).length > 0) return;
    setSaving(true);
    setFormError(null);
    try {
      const added = await complianceApi.addRequirement(framework.code, {
        clauseRef: clauseRef.trim(),
        title: title.trim(),
        description: description.trim(),
        domain: domain.trim(),
      });
      onAdded(added);
    } catch (err) {
      setFormError(errorText(err, 'Could not add the requirement.'));
      setSaving(false);
    }
  }

  return (
    <Modal
      open={open}
      title={`Add requirement · ${frameworkLabel(framework)}`}
      onClose={onClose}
      footer={
        <>
          <Button variant="outline" onClick={onClose}>
            Cancel
          </Button>
          <Button type="submit" form="requirement-form" disabled={saving}>
            {saving ? 'Adding...' : 'Add requirement'}
          </Button>
        </>
      }
    >
      <form id="requirement-form" onSubmit={submit} noValidate>
        {formError && (
          <div className="error" role="alert">
            {formError}
          </div>
        )}
        <div className="ctl-form-grid">
          <FormField
            label="ID *"
            value={clauseRef}
            maxLength={30}
            placeholder="e.g. AC-01"
            error={errors.clauseRef}
            onChange={(e) => setClauseRef(e.target.value)}
            autoFocus
          />
          <FormField
            label="Domain"
            value={domain}
            maxLength={100}
            placeholder="e.g. Access control"
            onChange={(e) => setDomain(e.target.value)}
          />
        </div>
        <FormField
          label="Requirement *"
          value={title}
          maxLength={255}
          placeholder="What must be true"
          error={errors.title}
          onChange={(e) => setTitle(e.target.value)}
        />
        <FormField label="Description" hint="Optional. Up to 2,000 characters.">
          {(props) => (
            <textarea
              {...props}
              rows={3}
              maxLength={2000}
              value={description}
              onChange={(e) => setDescription(e.target.value)}
            />
          )}
        </FormField>
      </form>
    </Modal>
  );
}

// ---- Import requirements from CSV into an existing custom framework ----

interface ImportModalProps {
  open: boolean;
  framework: Framework;
  onClose: () => void;
  onImported: (count: number) => void;
}

export function ImportModal({ open, framework, onClose, onImported }: ImportModalProps) {
  const [file, setFile] = useState<File | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [saving, setSaving] = useState(false);

  async function submit(event: FormEvent) {
    event.preventDefault();
    if (!file) {
      setError('Choose a CSV file.');
      return;
    }
    if (error) return;
    setSaving(true);
    try {
      const { imported } = await complianceApi.importRequirements(framework.code, file);
      onImported(imported);
    } catch (err) {
      setError(errorText(err, 'The CSV could not be imported.'));
      setSaving(false);
    }
  }

  return (
    <Modal
      open={open}
      title={`Import requirements · ${frameworkLabel(framework)}`}
      onClose={onClose}
      footer={
        <>
          <Button variant="outline" onClick={onClose}>
            Cancel
          </Button>
          <Button type="submit" form="import-form" disabled={saving || !file}>
            {saving ? 'Importing...' : 'Import'}
          </Button>
        </>
      }
    >
      <form id="import-form" onSubmit={submit} noValidate>
        <CsvDropZone
          file={file}
          error={error}
          onFile={(chosen) => {
            setError(checkCsv(chosen));
            setFile(chosen);
          }}
        />
      </form>
    </Modal>
  );
}

// ---- Archive ----

interface ArchiveModalProps {
  open: boolean;
  framework: Framework;
  onClose: () => void;
  onArchived: () => void;
}

export function ArchiveModal({ open, framework, onClose, onArchived }: ArchiveModalProps) {
  const [error, setError] = useState<string | null>(null);
  const [saving, setSaving] = useState(false);

  async function archive() {
    setSaving(true);
    setError(null);
    try {
      await complianceApi.archiveFramework(framework.code);
      onArchived();
    } catch (err) {
      setError(errorText(err, 'Could not archive the framework.'));
      setSaving(false);
    }
  }

  return (
    <Modal
      open={open}
      title="Archive framework"
      onClose={onClose}
      footer={
        <>
          <Button variant="outline" onClick={onClose}>
            Cancel
          </Button>
          <Button variant="danger" onClick={archive} disabled={saving}>
            {saving ? 'Archiving...' : 'Archive'}
          </Button>
        </>
      }
    >
      {error && (
        <div className="error" role="alert">
          {error}
        </div>
      )}
      <p className="fw-modal-text">
        <strong>{framework.name}</strong> will be hidden from Compliance, Dashboard and Reports and can no longer be
        edited. Its requirements and past assessments are kept.
      </p>
    </Modal>
  );
}
