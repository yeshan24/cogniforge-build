import { api, withPage } from './client';
import type { CreateUserResponse, Page, Role } from './client';
import type { StatusTone } from '../components/StatusBadge';

export type UserStatus = 'INVITED' | 'ACTIVE' | 'DISABLED';

// Admin view of a user. The server never sends password or invitation token hashes.
export interface AdminUser {
  id: number;
  email: string;
  fullName: string;
  role: Role;
  status: UserStatus;
  createdAt: string;
  invitationExpiresAt: string | null;
  /** Inactive and has set a password before, so it can be switched back on. */
  canActivate: boolean;
}

export interface InviteRequest {
  email: string;
  fullName: string;
  role: Role;
}

export const USER_STATUS_LABELS: Record<UserStatus, string> = {
  ACTIVE: 'Active',
  INVITED: 'Invited',
  DISABLED: 'Inactive',
};

export const USER_STATUS_TONES: Record<UserStatus, StatusTone> = {
  ACTIVE: 'success',
  INVITED: 'warning',
  DISABLED: 'neutral',
};

// Short summary of what each role may do, shown in the side panel.
export const ROLE_SUMMARIES: Record<Role, string> = {
  SECURITY_MANAGER: 'Full access',
  COMPLIANCE_OFFICER: 'Frameworks, controls, reports',
  SECURITY_OFFICER: 'Controls, evidence, actions',
  INTERNAL_ASSESSOR: 'Assessments & findings',
  IT_ADMINISTRATOR: 'Users & system settings',
  EXECUTIVE_REVIEWER: 'Reviews & approves policies; reads dashboards & reports',
};

export function isInviteExpired(user: AdminUser): boolean {
  return user.status === 'INVITED' && user.invitationExpiresAt !== null && new Date(user.invitationExpiresAt) < new Date();
}

/** The link the invitee opens to set a password. Built only to show it once. */
export function activationLink(token: string): string {
  return `${window.location.origin}/activate#token=${encodeURIComponent(token)}`;
}

// Every call is refused by the server unless the user is an IT_ADMINISTRATOR.
export const usersApi = {
  list: (page?: Page) => api.get<AdminUser[]>(withPage('/api/admin/users', page)),
  invite: (body: InviteRequest) => api.post<CreateUserResponse>('/api/admin/users', body),
  deactivate: (id: number) => api.post<AdminUser>(`/api/admin/users/${id}/deactivate`),
  activate: (id: number) => api.post<AdminUser>(`/api/admin/users/${id}/activate`),
};
