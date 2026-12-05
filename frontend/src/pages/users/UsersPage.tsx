import { useCallback, useEffect, useMemo, useState } from 'react';
import { ApiError, ROLES } from '../../api/client';
import type { Role } from '../../api/client';
import { formatDate } from '../../api/actions';
import { initialsOf } from '../../api/controls';
import {
  ROLE_SUMMARIES,
  USER_STATUS_LABELS,
  USER_STATUS_TONES,
  isInviteExpired,
  usersApi,
} from '../../api/users';
import type { AdminUser, UserStatus } from '../../api/users';
import { ROLE_LABELS } from '../../auth/roles';
import Button from '../../components/Button';
import DataTable from '../../components/DataTable';
import type { Column } from '../../components/DataTable';
import { LockIcon, PlusIcon, SearchIcon } from '../../components/Icons';
import PageHeader from '../../components/PageHeader';
import StatusBadge from '../../components/StatusBadge';
import InviteUserModal from './InviteUserModal';

interface Loaded {
  rows: AdminUser[];
  error: string | null;
}

const STATUSES: UserStatus[] = ['ACTIVE', 'INVITED', 'DISABLED'];

export default function UsersPage() {
  const [loaded, setLoaded] = useState<Loaded | null>(null);
  const [query, setQuery] = useState('');
  const [roleFilter, setRoleFilter] = useState<Role | 'ALL'>('ALL');
  const [statusFilter, setStatusFilter] = useState<UserStatus | 'ALL'>('ALL');
  const [inviting, setInviting] = useState(false);
  const [busyId, setBusyId] = useState<number | null>(null);
  const [actionError, setActionError] = useState<string | null>(null);

  const load = useCallback(() => {
    return usersApi
      .list()
      .then((rows) => setLoaded({ rows, error: null }))
      .catch((err: unknown) =>
        setLoaded({ rows: [], error: err instanceof ApiError ? err.message : 'Could not load users.' }),
      );
  }, []);

  useEffect(() => {
    void load();
  }, [load]);

  const rows = useMemo(() => loaded?.rows ?? [], [loaded]);
  const visible = useMemo(() => {
    const q = query.trim().toLowerCase();
    return rows.filter(
      (u) =>
        (roleFilter === 'ALL' || u.role === roleFilter) &&
        (statusFilter === 'ALL' || u.status === statusFilter) &&
        (!q || u.fullName.toLowerCase().includes(q) || u.email.toLowerCase().includes(q)),
    );
  }, [rows, query, roleFilter, statusFilter]);

  async function toggle(user: AdminUser) {
    const deactivating = user.status !== 'DISABLED';
    if (deactivating && !window.confirm(`Deactivate ${user.fullName}? They lose access straight away.`)) return;
    setActionError(null);
    setBusyId(user.id);
    try {
      const updated = deactivating ? await usersApi.deactivate(user.id) : await usersApi.activate(user.id);
      setLoaded((prev) => prev && { ...prev, rows: prev.rows.map((u) => (u.id === updated.id ? updated : u)) });
    } catch (err) {
      setActionError(err instanceof ApiError ? err.message : 'Could not update the user.');
    } finally {
      setBusyId(null);
    }
  }

  const columns: Column<AdminUser>[] = [
    {
      key: 'user',
      header: 'User',
      width: '34%',
      render: (u) => (
        <span className="usr-user">
          <span className="usr-avatar" aria-hidden="true">{initialsOf(u.fullName)}</span>
          <span className="usr-user-text">
            <span className="usr-name">{u.fullName}</span>
            <span className="usr-email">{u.email}</span>
          </span>
        </span>
      ),
    },
    {
      key: 'role',
      header: 'Role',
      render: (u) => <span className="ui-status usr-role"><span className="ui-status-dot" aria-hidden="true" />{ROLE_LABELS[u.role]}</span>,
    },
    {
      key: 'added',
      header: 'Added',
      render: (u) => <span className="usr-nowrap">{formatDate(u.createdAt)}</span>,
    },
    {
      key: 'status',
      header: 'Status',
      render: (u) =>
        isInviteExpired(u) ? (
          <StatusBadge tone="danger">Invite expired</StatusBadge>
        ) : (
          <StatusBadge tone={USER_STATUS_TONES[u.status]}>{USER_STATUS_LABELS[u.status]}</StatusBadge>
        ),
    },
    {
      key: 'actions',
      header: '',
      align: 'right',
      render: (u) => {
        // An invitee who never set a password cannot be switched on: they need a new invitation.
        if (u.status === 'DISABLED' && !u.canActivate) return null;
        return (
          <Button
            variant={u.status === 'DISABLED' ? 'outline' : 'ghost'}
            className="usr-action"
            disabled={busyId === u.id}
            onClick={() => void toggle(u)}
          >
            {u.status === 'DISABLED' ? 'Activate' : 'Deactivate'}
          </Button>
        );
      },
    },
  ];

  const counts = useMemo(() => {
    const map = new Map<Role, number>();
    rows.forEach((u) => map.set(u.role, (map.get(u.role) ?? 0) + 1));
    return map;
  }, [rows]);

  return (
    <>
      <PageHeader
        title="Users & Access"
        subtitle="Accounts, roles and permissions"
        actions={
          <Button icon={<PlusIcon size={16} />} onClick={() => setInviting(true)}>
            Invite user
          </Button>
        }
      />

      <div className="usr-layout">
        <div className="usr-main">
          <div className="ctl-toolbar">
            <label className="ctl-search">
              <SearchIcon size={15} />
              <input
                type="search"
                placeholder="Search name or email"
                aria-label="Search users"
                value={query}
                onChange={(e) => setQuery(e.target.value)}
              />
            </label>
            <div className="ctl-toolbar-right">
              <select
                className="ctl-select"
                aria-label="Filter by role"
                value={roleFilter}
                onChange={(e) => setRoleFilter(e.target.value as Role | 'ALL')}
              >
                <option value="ALL">All roles</option>
                {ROLES.map((r) => (
                  <option key={r} value={r}>
                    {ROLE_LABELS[r]}
                  </option>
                ))}
              </select>
              <select
                className="ctl-select"
                aria-label="Filter by status"
                value={statusFilter}
                onChange={(e) => setStatusFilter(e.target.value as UserStatus | 'ALL')}
              >
                <option value="ALL">All statuses</option>
                {STATUSES.map((s) => (
                  <option key={s} value={s}>
                    {USER_STATUS_LABELS[s]}
                  </option>
                ))}
              </select>
            </div>
          </div>

          {actionError && (
            <div className="error" role="alert">
              {actionError}
            </div>
          )}

          <DataTable
            columns={columns}
            rows={visible}
            rowKey={(u) => String(u.id)}
            loading={!loaded}
            error={loaded?.error}
            emptyText={rows.length === 0 ? 'No users yet.' : 'No users match these filters.'}
          />
        </div>

        <aside className="ui-card usr-roles" aria-labelledby="usr-roles-title">
          <h2 id="usr-roles-title" className="usr-roles-title">Roles & permissions</h2>
          <ul className="usr-role-list">
            {ROLES.map((r) => (
              <li key={r}>
                <span className="usr-role-text">
                  <span className="usr-role-name">{ROLE_LABELS[r]}</span>
                  <span className="usr-role-summary">{ROLE_SUMMARIES[r]}</span>
                </span>
                <StatusBadge>
                  {counts.get(r) ?? 0} {(counts.get(r) ?? 0) === 1 ? 'user' : 'users'}
                </StatusBadge>
              </li>
            ))}
          </ul>
          <p className="usr-roles-note">
            <LockIcon />
            Permissions are enforced by role-based access control on every API call.
          </p>
        </aside>
      </div>

      <InviteUserModal open={inviting} onClose={() => setInviting(false)} onInvited={() => void load()} />
    </>
  );
}
