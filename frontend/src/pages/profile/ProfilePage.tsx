import { useCallback, useEffect, useRef, useState } from 'react';
import type { FormEvent, KeyboardEvent, RefObject } from 'react';
import { useNavigate } from 'react-router-dom';
import { accountApi } from '../../api/account';
import type { AccountSession, Profile } from '../../api/account';
import { ApiError } from '../../api/client';
import { useAuth } from '../../auth/AuthContext';
import { MAX_PASSWORD_LENGTH, MIN_PASSWORD_LENGTH } from '../../auth/password';
import { ROLE_LABELS } from '../../auth/roles';
import Button from '../../components/Button';
import FormField from '../../components/FormField';
import { CheckIcon, DeviceIcon, LockIcon, LogOutIcon, MailIcon, RefreshIcon } from '../../components/Icons';
import Modal from '../../components/Modal';
import PageHeader from '../../components/PageHeader';
import { initials } from '../../components/initials';
import { useVisiblePolling } from '../../components/useVisiblePolling';

type Tab = 'profile' | 'security';
const TABS: { key: Tab; label: string }[] = [
  { key: 'profile', label: 'Profile' },
  { key: 'security', label: 'Security' },
];

function message(error: unknown, fallback: string): string {
  return error instanceof ApiError ? error.message : fallback;
}

function formatDate(iso: string): string {
  return new Date(iso).toLocaleDateString(undefined, { day: 'numeric', month: 'short', year: 'numeric' });
}

function timeAgo(iso: string): string {
  const minutes = Math.round((Date.now() - new Date(iso).getTime()) / 60_000);
  if (minutes < 2) return 'just now';
  if (minutes < 60) return `${minutes} minutes ago`;
  const hours = Math.round(minutes / 60);
  if (hours < 24) return hours === 1 ? '1 hour ago' : `${hours} hours ago`;
  const days = Math.round(hours / 24);
  return days === 1 ? '1 day ago' : `${days} days ago`;
}

export default function ProfilePage() {
  const { updateFullName, logout } = useAuth();
  const navigate = useNavigate();
  const [tab, setTab] = useState<Tab>('profile');
  const [profile, setProfile] = useState<Profile | null>(null);
  const [loadError, setLoadError] = useState<string | null>(null);
  const [name, setName] = useState('');
  const [saving, setSaving] = useState(false);
  const [saveError, setSaveError] = useState<string | null>(null);
  const [saved, setSaved] = useState(false);
  const tabRefs = useRef<(HTMLButtonElement | null)[]>([]);
  const passwordRef = useRef<HTMLInputElement>(null);
  const focusPassword = useRef(false);

  const sessions = useSessions();

  useEffect(() => {
    let active = true;
    accountApi.me().then(
      (p) => {
        if (!active) return;
        setProfile(p);
        setName(p.fullName);
      },
      (e) => active && setLoadError(message(e, 'Could not load your profile.')),
    );
    return () => {
      active = false;
    };
  }, []);

  // "Change" on the profile tab opens the security tab with the password form focused.
  useEffect(() => {
    if (tab === 'security' && focusPassword.current) {
      passwordRef.current?.focus();
      focusPassword.current = false;
    }
  }, [tab]);

  const trimmed = name.trim();
  const dirty = profile !== null && trimmed !== profile.fullName;

  async function saveProfile(event: FormEvent) {
    event.preventDefault();
    if (!dirty || saving) return;
    if (!trimmed) {
      setSaveError('Enter your full name.');
      return;
    }
    setSaving(true);
    setSaveError(null);
    setSaved(false);
    try {
      const updated = await accountApi.updateMe(trimmed);
      setProfile(updated);
      setName(updated.fullName);
      updateFullName(updated.fullName);
      setSaved(true);
    } catch (e) {
      setSaveError(message(e, 'Could not save your profile.'));
    } finally {
      setSaving(false);
    }
  }

  function onTabKey(event: KeyboardEvent<HTMLButtonElement>, index: number) {
    let next = -1;
    if (event.key === 'ArrowRight') next = (index + 1) % TABS.length;
    else if (event.key === 'ArrowLeft') next = (index - 1 + TABS.length) % TABS.length;
    else if (event.key === 'Home') next = 0;
    else if (event.key === 'End') next = TABS.length - 1;
    if (next < 0) return;
    event.preventDefault();
    setTab(TABS[next].key);
    tabRefs.current[next]?.focus();
  }

  async function signOutEverywhere() {
    await accountApi.logoutAll();
    logout();
    navigate('/login', { replace: true });
  }

  return (
    <div className="prf-page">
      <PageHeader
        title="Profile & Settings"
        subtitle="Manage your account details, password and signed-in sessions"
        actions={
          tab === 'profile' && (
            <Button type="submit" form="profile-form" icon={<CheckIcon size={16} />} disabled={!dirty || saving}>
              {saving ? 'Saving...' : 'Save changes'}
            </Button>
          )
        }
      />

      <div className="cmp-tabs prf-tabs" role="tablist" aria-label="Settings">
        {TABS.map((t, index) => (
          <button
            key={t.key}
            ref={(el) => {
              tabRefs.current[index] = el;
            }}
            type="button"
            role="tab"
            id={`prf-tab-${t.key}`}
            aria-selected={tab === t.key}
            aria-controls={`prf-panel-${t.key}`}
            tabIndex={tab === t.key ? 0 : -1}
            className={tab === t.key ? 'cmp-tab active' : 'cmp-tab'}
            onClick={() => setTab(t.key)}
            onKeyDown={(event) => onTabKey(event, index)}
          >
            {t.label}
          </button>
        ))}
      </div>

      {loadError && (
        <div className="error" role="alert">
          {loadError}
        </div>
      )}

      {tab === 'profile' ? (
        <div className="prf-grid" role="tabpanel" id="prf-panel-profile" aria-labelledby="prf-tab-profile">
          <section className="ui-card prf-card" aria-labelledby="prf-name-heading">
            <div className="prf-identity">
              <span className="prf-avatar" aria-hidden="true">
                {initials(profile?.fullName ?? '')}
              </span>
              <div className="prf-identity-text">
                <h2 id="prf-name-heading">{profile?.fullName ?? 'Loading...'}</h2>
                {profile && <p>{ROLE_LABELS[profile.role]}</p>}
              </div>
            </div>

            <form id="profile-form" className="prf-form" onSubmit={saveProfile} noValidate>
              {saveError && (
                <div className="error prf-span" role="alert">
                  {saveError}
                </div>
              )}
              {saved && !dirty && (
                <div className="success prf-span" role="status">
                  Your profile was saved.
                </div>
              )}
              <FormField
                label="Full name"
                value={name}
                maxLength={150}
                autoComplete="name"
                required
                disabled={!profile}
                onChange={(event) => {
                  setName(event.target.value);
                  setSaved(false);
                }}
              />
              <FormField label="Work email" hint="Ask an administrator to change your email.">
                {(props) => (
                  <span className="prf-input-icon">
                    <MailIcon size={16} />
                    <input {...props} type="email" value={profile?.email ?? ''} readOnly />
                  </span>
                )}
              </FormField>
              <FormField
                label="Role"
                value={profile ? ROLE_LABELS[profile.role] : ''}
                hint="Assigned by an administrator"
                readOnly
              />
              <FormField label="Member since" value={profile ? formatDate(profile.memberSince) : ''} readOnly />
            </form>
          </section>

          <section className="ui-card prf-card" aria-labelledby="prf-security-heading">
            <h2 id="prf-security-heading" className="prf-card-title">
              Security
            </h2>
            <div className="prf-row">
              <div>
                <p className="prf-row-title">Password</p>
                <p className="prf-row-sub">At least {MIN_PASSWORD_LENGTH} characters</p>
              </div>
              <Button
                variant="outline"
                onClick={() => {
                  focusPassword.current = true;
                  setTab('security');
                }}
              >
                Change
              </Button>
            </div>
            <SessionList state={sessions} />
          </section>
        </div>
      ) : (
        <div className="prf-grid" role="tabpanel" id="prf-panel-security" aria-labelledby="prf-tab-security">
          <section className="ui-card prf-card" aria-labelledby="prf-password-heading">
            <h2 id="prf-password-heading" className="prf-card-title">
              Change password
            </h2>
            <ChangePasswordForm inputRef={passwordRef} onChanged={sessions.reload} />
          </section>
          <section className="ui-card prf-card" aria-labelledby="prf-sessions-heading">
            <h2 id="prf-sessions-heading" className="prf-card-title">
              Signed-in sessions
            </h2>
            <SessionList state={sessions} onSignOutEverywhere={signOutEverywhere} showHeading={false} />
          </section>
        </div>
      )}
    </div>
  );
}

/** The sessions list reloads this often while the page is open and the tab is visible. */
const SESSIONS_POLL_MS = 30_000;

interface SessionsState {
  sessions: AccountSession[] | null;
  error: string | null;
  loading: boolean;
  reload: () => void;
  revoke: (id: string) => Promise<void>;
}

function useSessions(): SessionsState {
  const [sessions, setSessions] = useState<AccountSession[] | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [loading, setLoading] = useState(true);
  // Only the newest request may update the list, so a slow reload cannot bring back a revoked session.
  const generation = useRef(0);

  // Quiet load for the first fetch and the polling; reload also shows "Refreshing...".
  const load = useCallback(() => {
    const mine = ++generation.current;
    accountApi.sessions().then(
      (list) => {
        if (mine !== generation.current) return;
        setSessions(list);
        setError(null);
        setLoading(false);
      },
      (e) => {
        if (mine !== generation.current) return;
        setError(message(e, 'Could not load your sessions.'));
        setLoading(false);
      },
    );
  }, []);

  const reload = useCallback(() => {
    setLoading(true);
    load();
  }, [load]);

  useEffect(load, [load]);
  useVisiblePolling(load, SESSIONS_POLL_MS);

  const revoke = useCallback(
    async (id: string) => {
      try {
        await accountApi.revokeSession(id);
        generation.current++;
        setSessions((list) => list?.filter((s) => s.id !== id) ?? null);
        setError(null);
      } catch (e) {
        setError(message(e, 'Could not sign out that session.'));
      }
      reload();
    },
    [reload],
  );

  return { sessions, error, loading, reload, revoke };
}

function SessionList({
  state,
  onSignOutEverywhere,
  showHeading = true,
}: {
  state: SessionsState;
  onSignOutEverywhere?: () => Promise<void>;
  showHeading?: boolean;
}) {
  const [confirming, setConfirming] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const { sessions } = state;

  async function confirm() {
    if (!onSignOutEverywhere) return;
    setBusy(true);
    setError(null);
    try {
      await onSignOutEverywhere();
    } catch (e) {
      setError(message(e, 'Could not sign out everywhere.'));
      setBusy(false);
    }
  }

  return (
    <div className="prf-sessions">
      <div className="prf-sessions-head">
        {showHeading ? <h3 className="prf-overline">Active sessions</h3> : <span />}
        <button
          type="button"
          className="prf-refresh"
          onClick={state.reload}
          disabled={state.loading}
          aria-busy={state.loading}
        >
          <RefreshIcon size={14} />
          {state.loading ? 'Refreshing...' : 'Refresh'}
        </button>
      </div>
      {state.error && (
        <div className="error" role="alert">
          {state.error}
        </div>
      )}
      {sessions === null && !state.error && <p className="prf-row-sub">Loading sessions...</p>}
      {sessions?.length === 0 && <p className="prf-row-sub">No other active sessions.</p>}
      <ul className="prf-session-list">
        {sessions?.map((s) => (
          <li key={s.id} className="prf-session">
            <span className="prf-session-icon" aria-hidden="true">
              <DeviceIcon size={16} />
            </span>
            <span className="prf-session-text">
              <span className="prf-session-title">{s.current ? 'This browser' : 'Another browser'}</span>
              <span className="prf-session-sub">
                Signed in {formatDate(s.signedInAt)} · Active {timeAgo(s.lastActiveAt)}
              </span>
            </span>
            {s.current ? (
              <span className="prf-current">
                <span className="shell-dot" aria-hidden="true" />
                Current
              </span>
            ) : (
              <button
                type="button"
                className="prf-signout"
                aria-label={`Sign out the browser signed in ${formatDate(s.signedInAt)}`}
                onClick={() => void state.revoke(s.id)}
              >
                Sign out
              </button>
            )}
          </li>
        ))}
      </ul>
      {onSignOutEverywhere && (
        <>
          <p className="prf-row-sub prf-note">
            Signing out everywhere ends every session, this one included. Pages already open elsewhere stop working
            within 15 minutes.
          </p>
          <Button variant="outline" className="prf-danger-btn" icon={<LogOutIcon size={16} />} onClick={() => setConfirming(true)}>
            Sign out everywhere
          </Button>
          <Modal
            open={confirming}
            title="Sign out everywhere?"
            onClose={() => !busy && setConfirming(false)}
            footer={
              <>
                <Button variant="outline" onClick={() => setConfirming(false)} disabled={busy}>
                  Cancel
                </Button>
                <Button variant="danger" onClick={() => void confirm()} disabled={busy}>
                  {busy ? 'Signing out...' : 'Sign out everywhere'}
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
              Every browser signed in to your account, including this one, will be signed out. You will need to sign in
              again.
            </p>
          </Modal>
        </>
      )}
    </div>
  );
}

function ChangePasswordForm({
  inputRef,
  onChanged,
}: {
  inputRef: RefObject<HTMLInputElement | null>;
  onChanged: () => void;
}) {
  const [current, setCurrent] = useState('');
  const [next, setNext] = useState('');
  const [confirm, setConfirm] = useState('');
  const [errors, setErrors] = useState<{ current?: string; next?: string; confirm?: string }>({});
  const [formError, setFormError] = useState<string | null>(null);
  const [done, setDone] = useState(false);
  const [busy, setBusy] = useState(false);

  async function submit(event: FormEvent) {
    event.preventDefault();
    const found: typeof errors = {};
    if (!current) found.current = 'Enter your current password.';
    if (next.length < MIN_PASSWORD_LENGTH) found.next = `Use at least ${MIN_PASSWORD_LENGTH} characters.`;
    else if (next.length > MAX_PASSWORD_LENGTH) found.next = `Use at most ${MAX_PASSWORD_LENGTH} characters.`;
    else if (next === current) found.next = 'Choose a password different from the current one.';
    if (!found.next && confirm !== next) found.confirm = 'The two passwords do not match.';
    setErrors(found);
    setFormError(null);
    setDone(false);
    if (Object.keys(found).length > 0) return;

    setBusy(true);
    try {
      await accountApi.changePassword(current, next);
      setCurrent('');
      setNext('');
      setConfirm('');
      setDone(true);
      onChanged();
    } catch (e) {
      if (e instanceof ApiError && e.message === 'Current password is incorrect') {
        setErrors({ current: e.message + '.' });
      } else {
        setFormError(message(e, 'Could not change your password.'));
      }
    } finally {
      setBusy(false);
    }
  }

  return (
    <form className="prf-password" onSubmit={submit} noValidate>
      {formError && (
        <div className="error" role="alert">
          {formError}
        </div>
      )}
      {done && (
        <div className="success" role="status">
          Password changed. Your other sessions were signed out.
        </div>
      )}
      <FormField label="Current password" error={errors.current}>
        {(props) => (
          <input
            {...props}
            ref={inputRef}
            type="password"
            autoComplete="current-password"
            value={current}
            maxLength={MAX_PASSWORD_LENGTH}
            onChange={(event) => setCurrent(event.target.value)}
          />
        )}
      </FormField>
      <FormField
        label="New password"
        type="password"
        autoComplete="new-password"
        value={next}
        maxLength={MAX_PASSWORD_LENGTH}
        hint={`At least ${MIN_PASSWORD_LENGTH} characters, different from your current password.`}
        error={errors.next}
        onChange={(event) => setNext(event.target.value)}
      />
      <FormField
        label="Confirm new password"
        type="password"
        autoComplete="new-password"
        value={confirm}
        maxLength={MAX_PASSWORD_LENGTH}
        error={errors.confirm}
        onChange={(event) => setConfirm(event.target.value)}
      />
      <Button type="submit" icon={<LockIcon size={16} />} disabled={busy}>
        {busy ? 'Updating...' : 'Update password'}
      </Button>
    </form>
  );
}
