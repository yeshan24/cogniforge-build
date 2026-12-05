import { api } from './client';
import type { StatusTone } from '../components/StatusBadge';

// Display statuses. EXPIRING and EXPIRED are worked out on the server from the expiry date.
export type PolicyStatus =
  | 'DRAFT'
  | 'IN_REVIEW'
  | 'CHANGES_REQUESTED'
  | 'APPROVED'
  | 'PUBLISHED'
  | 'SUPERSEDED'
  | 'EXPIRING'
  | 'EXPIRED';

export interface PolicySummary {
  id: number;
  title: string;
  category: string;
  version: string;
  status: PolicyStatus;
  ownerName: string;
  expiry: string | null;
}

export interface PolicyCounts {
  draft: number;
  inReview: number;
  approved: number;
  expiring: number;
}

export interface PolicyVersion {
  id: number;
  version: string;
  status: PolicyStatus;
  changeNote: string;
  author: string;
  effectiveDate: string;
  expiryDate: string;
  reviewComment: string | null;
  reviewer: string | null;
  reviewedAt: string | null;
  fileName: string | null;
}

export interface PolicyDetail {
  id: number;
  title: string;
  category: string;
  owner: string;
  status: PolicyStatus | null;
  versions: PolicyVersion[];
  controls: string[];
}

export interface QueueItem {
  versionId: number;
  policyId: number;
  title: string;
  version: string;
  submittedBy: string;
  waitingDays: number;
  changeNote: string;
  status: PolicyStatus;
  reviewer: string | null;
  reviewComment: string | null;
}

export type QueueView = 'pending' | 'approved' | 'rejected';

export interface NewPolicyInput {
  title: string;
  category: string;
  effectiveDate: string;
  expiryDate: string;
  version: string;
  changeNote: string;
  fileName: string | null;
  ownerId: number | null;
}

export interface NewVersionInput {
  version: string;
  changeNote: string;
  effectiveDate: string;
  expiryDate: string;
  fileName: string | null;
}

export type ReviewDecision = 'APPROVE' | 'REQUEST_CHANGES';

export const policiesApi = {
  list: () => api.get<PolicySummary[]>('/api/policies'),
  summary: () => api.get<PolicyCounts>('/api/policies/summary'),
  get: (id: number) => api.get<PolicyDetail>(`/api/policies/${id}`),
  queue: (view: QueueView) => api.get<QueueItem[]>(`/api/policies/approvals?view=${view}`),
  create: (input: NewPolicyInput) => api.post<{ id: number }>('/api/policies', input),
  addVersion: (id: number, input: NewVersionInput) => api.post<{ id: number }>(`/api/policies/${id}/versions`, input),
  submit: (versionId: number) => api.post<void>(`/api/policies/versions/${versionId}/submit`),
  review: (versionId: number, decision: ReviewDecision, comment: string | null) =>
    api.post<void>(`/api/policies/versions/${versionId}/review`, { decision, comment }),
  publish: (versionId: number) => api.post<void>(`/api/policies/versions/${versionId}/publish`),
  setControls: (id: number, controlIds: number[]) => api.put<void>(`/api/policies/${id}/controls`, { controlIds }),
};

// ---- Display helpers shared by the Policies pages ----

export const POLICY_CATEGORIES = ['Governance', 'Access', 'People', 'Operations', 'Physical', 'Third party', 'Technical'];

export const POLICY_STATUS_LABELS: Record<PolicyStatus, string> = {
  DRAFT: 'Draft',
  IN_REVIEW: 'In review',
  CHANGES_REQUESTED: 'Changes requested',
  APPROVED: 'Approved',
  PUBLISHED: 'Published',
  SUPERSEDED: 'Superseded',
  EXPIRING: 'Expiring',
  EXPIRED: 'Expired',
};

export const POLICY_STATUS_TONES: Record<PolicyStatus, StatusTone> = {
  DRAFT: 'neutral',
  IN_REVIEW: 'info',
  CHANGES_REQUESTED: 'warning',
  APPROVED: 'success',
  PUBLISHED: 'success',
  SUPERSEDED: 'neutral',
  EXPIRING: 'warning',
  EXPIRED: 'danger',
};

// Statuses offered in the list filter. Published counts as approved in the design.
export const POLICY_FILTERS: PolicyStatus[] = ['DRAFT', 'IN_REVIEW', 'CHANGES_REQUESTED', 'APPROVED', 'EXPIRING', 'EXPIRED'];

export function matchesFilter(status: PolicyStatus, filter: PolicyStatus | 'ALL'): boolean {
  if (filter === 'ALL') return true;
  if (filter === 'APPROVED') return status === 'APPROVED' || status === 'PUBLISHED';
  return status === filter;
}

export const versionLabel = (v: string) => (v.startsWith('v') ? v : `v${v}`);

// Whole days from today to a yyyy-MM-dd date (negative once it has passed).
export function daysUntil(date: string): number {
  const target = new Date(`${date}T00:00:00`);
  const now = new Date();
  const today = new Date(now.getFullYear(), now.getMonth(), now.getDate());
  return Math.round((target.getTime() - today.getTime()) / 86_400_000);
}

// The register as CSV, built in the browser from the list already loaded.
export function registerCsv(rows: PolicySummary[]): string {
  const cell = (v: string) => `"${v.replace(/"/g, '""')}"`;
  const lines = [['Document', 'Category', 'Version', 'Status', 'Owner', 'Expiry']];
  for (const p of rows) {
    lines.push([p.title, p.category, versionLabel(p.version), POLICY_STATUS_LABELS[p.status], p.ownerName, p.expiry ?? '']);
  }
  return lines.map((l) => l.map(cell).join(',')).join('\r\n');
}
