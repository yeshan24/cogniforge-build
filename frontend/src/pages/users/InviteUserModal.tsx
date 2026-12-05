import { useState } from 'react';
import type { FormEvent } from 'react';
import { ApiError, ROLES } from '../../api/client';
import type { Role } from '../../api/client';
import { activationLink, usersApi } from '../../api/users';
import { ROLE_LABELS } from '../../auth/roles';
import Button from '../../components/Button';
import FormField from '../../components/FormField';
import { CheckIcon, LinkIcon, WarningIcon } from '../../components/Icons';
import Modal from '../../components/Modal';

interface InviteUserModalProps {
  open: boolean;
  onClose: () => void;
  /** Called after the server created the user, so the list can reload. */
  onInvited: () => void;
}

export default function InviteUserModal({ open, onClose, onInvited }: InviteUserModalProps) {
  const [fullName, setFullName] = useState('');
  const [email, setEmail] = useState('');
  const [role, setRole] = useState<Role>('SECURITY_OFFICER');
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  // The one-time link. Kept only while this dialog is open, never logged or stored.
  const [link, setLink] = useState<string | null>(null);
  const [copied, setCopied] = useState(false);

  function close() {
    setFullName('');
    setEmail('');
    setRole('SECURITY_OFFICER');
    setError(null);
    setLink(null);
    setCopied(false);
    onClose();
  }

  async function submit(event: FormEvent) {
    event.preventDefault();
    setError(null);
    setBusy(true);
    try {
      const result = await usersApi.invite({ fullName: fullName.trim(), email: email.trim(), role });
      setLink(activationLink(result.invitationToken));
      onInvited();
    } catch (err) {
      setError(err instanceof ApiError ? err.message : 'Could not send the invitation.');
    } finally {
      setBusy(false);
    }
  }

  async function copy() {
    if (!link) return;
    try {
      await navigator.clipboard.writeText(link);
      setCopied(true);
    } catch {
      setError('Could not copy. Select the link and copy it by hand.');
    }
  }

  if (link) {
    return (
      <Modal open={open} title="Invitation created" onClose={close} footer={<Button onClick={close}>Done</Button>}>
        <p className="usr-modal-text">
          Share this link privately with <strong>{email.trim()}</strong>. It works once and expires in 72 hours.
        </p>
        <div className="usr-link">
          <input readOnly value={link} aria-label="Activation link" onFocus={(e) => e.target.select()} />
          <Button variant="outline" icon={copied ? <CheckIcon size={15} /> : <LinkIcon size={15} />} onClick={copy}>
            {copied ? 'Copied' : 'Copy'}
          </Button>
        </div>
        <p className="usr-warning">
          <WarningIcon size={15} />
          This link is shown only now. Close this dialog and it cannot be shown again.
        </p>
        {error && <div className="error" role="alert">{error}</div>}
      </Modal>
    );
  }

  return (
    <Modal
      open={open}
      title="Invite user"
      onClose={close}
      footer={
        <>
          <Button variant="outline" onClick={close}>
            Cancel
          </Button>
          <Button type="submit" form="invite-user-form" disabled={busy}>
            {busy ? 'Inviting...' : 'Send invitation'}
          </Button>
        </>
      }
    >
      <form id="invite-user-form" onSubmit={submit}>
        <FormField
          label="Full name"
          value={fullName}
          onChange={(e) => setFullName(e.target.value)}
          required
          maxLength={150}
          autoComplete="off"
        />
        <FormField
          label="Work email"
          type="email"
          value={email}
          onChange={(e) => setEmail(e.target.value)}
          required
          maxLength={255}
          autoComplete="off"
        />
        <FormField label="Role" hint="Decides what the user can see and change.">
          {(props) => (
            <select {...props} value={role} onChange={(e) => setRole(e.target.value as Role)}>
              {ROLES.map((r) => (
                <option key={r} value={r}>
                  {ROLE_LABELS[r]}
                </option>
              ))}
            </select>
          )}
        </FormField>
        {error && <div className="error" role="alert">{error}</div>}
      </form>
    </Modal>
  );
}
