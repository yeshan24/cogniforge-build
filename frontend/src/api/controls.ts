import { api, withPage } from './client';
import type { Page, Requirement } from './client';
import type { StatusTone } from '../components/StatusBadge';

export type ControlCategory = 'ORGANIZATIONAL' | 'PEOPLE' | 'PHYSICAL' | 'TECHNOLOGICAL';
export type ControlStatus = 'PLANNED' | 'EFFECTIVE' | 'NEEDS_REVIEW' | 'INEFFECTIVE';
export type TestFrequency = 'MONTHLY' | 'QUARTERLY' | 'SEMI_ANNUALLY' | 'ANNUALLY';

export interface Control {
  id: number;
  code: string;
  name: string;
  category: ControlCategory;
  status: ControlStatus;
  ownerId: number | null;
  ownerName: string | null;
  description: string | null;
  testFrequency: TestFrequency;
  requirementCount: number;
  evidenceApproved: number;
  evidenceTotal: number;
}

export interface ControlInput {
  name: string;
  category: ControlCategory;
  status: ControlStatus;
  ownerId: number | null;
  description: string | null;
  testFrequency: TestFrequency;
}

export interface LinkedRequirement {
  id: number;
  clauseRef: string;
  title: string;
}

export interface LinkedPolicy {
  id: number;
  title: string;
  version: string | null;
  status: string | null;
}

export interface LinkedAction {
  id: number;
  title: string;
  status: string;
}

export interface ControlLinks {
  policies: LinkedPolicy[];
  actions: LinkedAction[];
}

export interface Evidence {
  id: number;
  controlId: number;
  title: string;
  evidenceType: string;
  collectedOn: string;
  validUntil: string;
  reviewStatus: string;
}

export interface MappingCell {
  controlId: number;
  requirementId: number;
}

export interface UserOption {
  id: number;
  fullName: string;
  role: string;
}

export interface PolicyOption {
  id: number;
  title: string;
  version: string | null;
  status: string | null;
}

export const FRAMEWORK = 'ISO27001';

export const controlsApi = {
  list: (page?: Page) => api.get<Control[]>(withPage('/api/controls', page)),
  get: (id: number) => api.get<Control>(`/api/controls/${id}`),
  nextCode: () => api.get<{ code: string }>('/api/controls/next-code'),
  create: (input: ControlInput & { code: string }) => api.post<Control>('/api/controls', input),
  update: (id: number, input: ControlInput) => api.put<Control>(`/api/controls/${id}`, input),
  requirements: (id: number) => api.get<LinkedRequirement[]>(`/api/controls/${id}/requirements`),
  setRequirements: (id: number, requirementIds: number[]) =>
    api.put<LinkedRequirement[]>(`/api/controls/${id}/requirements`, { requirementIds }),
  links: (id: number) => api.get<ControlLinks>(`/api/controls/${id}/links`),
  setPolicies: (id: number, policyIds: number[]) =>
    api.put<ControlLinks>(`/api/controls/${id}/policies`, { policyIds }),
  evidence: (id: number) => api.get<Evidence[]>(`/api/evidence/control/${id}`),
  mappings: () => api.get<MappingCell[]>('/api/controls/mappings'),
  frameworkRequirements: () => api.get<Requirement[]>(`/api/frameworks/${FRAMEWORK}/requirements`),
  users: () => api.get<UserOption[]>('/api/users'),
  policies: () => api.get<PolicyOption[]>('/api/policies'),
};

// ---- Display helpers shared by the Control Library pages ----

export const CATEGORY_LABELS: Record<ControlCategory, string> = {
  ORGANIZATIONAL: 'Organizational',
  PEOPLE: 'People',
  PHYSICAL: 'Physical',
  TECHNOLOGICAL: 'Technological',
};

export const STATUS_LABELS: Record<ControlStatus, string> = {
  PLANNED: 'Planned',
  EFFECTIVE: 'Effective',
  NEEDS_REVIEW: 'Needs review',
  INEFFECTIVE: 'Ineffective',
};

export const STATUS_TONES: Record<ControlStatus, StatusTone> = {
  PLANNED: 'neutral',
  EFFECTIVE: 'success',
  NEEDS_REVIEW: 'warning',
  INEFFECTIVE: 'danger',
};

export const FREQUENCY_LABELS: Record<TestFrequency, string> = {
  MONTHLY: 'Monthly',
  QUARTERLY: 'Quarterly',
  SEMI_ANNUALLY: 'Every 6 months',
  ANNUALLY: 'Annually',
};

// Evidence, policy and action statuses share one lookup: [label, tone].
const LINK_STATUS: Record<string, [string, StatusTone]> = {
  APPROVED: ['Approved', 'success'],
  PUBLISHED: ['Published', 'success'],
  SUBMITTED: ['In review', 'info'],
  IN_REVIEW: ['In review', 'info'],
  REJECTED: ['Rejected', 'danger'],
  CHANGES_REQUESTED: ['Changes requested', 'warning'],
  DRAFT: ['Draft', 'neutral'],
  SUPERSEDED: ['Superseded', 'neutral'],
  OPEN: ['Open', 'danger'],
  IN_PROGRESS: ['In progress', 'warning'],
  DONE: ['Done', 'success'],
};

export function linkStatus(status: string | null): [string, StatusTone] | null {
  if (!status) return null;
  return LINK_STATUS[status] ?? [status, 'neutral'];
}

export function initialsOf(name: string): string {
  return name
    .split(/\s+/)
    .filter(Boolean)
    .map((part) => part.charAt(0).toUpperCase())
    .join('')
    .slice(0, 2);
}

export function policyLabel(p: { title: string; version: string | null }): string {
  return p.version ? `${p.title} ${p.version}` : p.title;
}
