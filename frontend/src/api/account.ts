import { api } from './client';
import type { Role } from './client';

/** The signed-in user's own account. The server never sends password hashes or tokens. */
export interface Profile {
  email: string;
  fullName: string;
  role: Role;
  memberSince: string;
}

/** One signed-in browser. The id names the session only; it is not a token. */
export interface AccountSession {
  id: string;
  signedInAt: string;
  lastActiveAt: string;
  expiresAt: string;
  current: boolean;
}

export const accountApi = {
  me: () => api.get<Profile>('/api/auth/me'),
  updateMe: (fullName: string) => api.put<Profile>('/api/auth/me', { fullName }),
  changePassword: (currentPassword: string, newPassword: string) =>
    api.put<void>('/api/auth/password', { currentPassword, newPassword }),
  sessions: () => api.get<AccountSession[]>('/api/auth/sessions'),
  revokeSession: (id: string) => api.delete(`/api/auth/sessions/${encodeURIComponent(id)}`),
  logoutAll: () => api.post<void>('/api/auth/logout-all'),
};
