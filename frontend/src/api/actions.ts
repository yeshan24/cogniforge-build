import { api, withPage } from './client';
import type { Page } from './client';
import type { StatusTone } from '../components/StatusBadge';

export type ActionStatus = 'OPEN' | 'IN_PROGRESS' | 'DONE';

export interface Action {
  id: number;
  gapId: number;
  gapDescription: string;
  clauseRef: string;
  title: string;
  description: string | null;
  assigneeId: number | null;
  assigneeName: string | null;
  dueDate: string;
  status: ActionStatus;
  overdue: boolean;
  createdAt: string;
  createdByName: string;
  completedAt: string | null;
}

export interface ActionInput {
  gapId: number;
  title: string;
  description: string | null;
  assigneeId: number | null;
  dueDate: string;
}

export interface OpenGap {
  id: number;
  checklistItemId: number;
  description: string;
  status: string;
}

export const actionsApi = {
  list: (mine = false, page?: Page) => api.get<Action[]>(withPage(mine ? '/api/actions?mine=true' : '/api/actions', page)),
  get: (id: number) => api.get<Action>(`/api/actions/${id}`),
  create: (input: ActionInput) => api.post<{ id: number }>('/api/actions', input),
  setStatus: (id: number, status: ActionStatus) => api.put<void>(`/api/actions/${id}/status`, { status }),
  openGaps: () => api.get<OpenGap[]>('/api/assessments/gaps/open'),
};

// ---- Display helpers shared by the Actions pages ----

export const ACTION_STATUSES: ActionStatus[] = ['OPEN', 'IN_PROGRESS', 'DONE'];

export const ACTION_STATUS_LABELS: Record<ActionStatus, string> = {
  OPEN: 'Open',
  IN_PROGRESS: 'In progress',
  DONE: 'Done',
};

export const ACTION_STATUS_TONES: Record<ActionStatus, StatusTone> = {
  OPEN: 'neutral',
  IN_PROGRESS: 'info',
  DONE: 'success',
};

export const actionCode = (id: number) => `ACT-${String(id).padStart(3, '0')}`;
export const gapCode = (id: number) => `GAP-${String(id).padStart(3, '0')}`;

// Dates arrive as yyyy-MM-dd (due dates) or ISO timestamps. Shown as "25 Oct 2026".
export function formatDate(value: string, withYear = true): string {
  const date = /^\d{4}-\d{2}-\d{2}$/.test(value) ? new Date(`${value}T00:00:00`) : new Date(value);
  return date.toLocaleDateString('en-GB', { day: '2-digit', month: 'short', ...(withYear ? { year: 'numeric' } : {}) });
}
