import { api, withPage } from './client';
import type { Framework, Page, Requirement } from './client';
import type { StatusTone } from '../components/StatusBadge';

export type RequirementStatus = 'COVERED' | 'PARTIAL' | 'GAP' | 'NOT_ASSESSED';
export type ChecklistResult = 'PASS' | 'FAIL' | 'NOT_ASSESSED';

export interface RequirementStatusRow {
  id: number;
  clauseRef: string;
  title: string;
  controlCount: number;
  effectiveControls: number;
  status: RequirementStatus;
}

export interface AssessmentSummary {
  id: number;
  title: string;
  frameworkCode: string;
  frameworkName: string;
  createdByName: string;
  createdAt: string;
  totalItems: number;
  assessedItems: number;
  failedItems: number;
}

export interface ChecklistItem {
  id: number;
  requirementId: number;
  clauseRef: string;
  title: string;
  result: ChecklistResult;
  evidenceCount: number;
}

export interface GapRow {
  id: number;
  description: string;
  status: 'OPEN' | 'RESOLVED';
  createdAt: string;
  requirementId: number;
  clauseRef: string;
  requirementTitle: string;
  assessmentId: number;
  assessmentTitle: string;
  actionId: number | null;
  actionStatus: string | null;
}

export interface MappedControl {
  id: number;
  code: string;
  name: string;
  status: string;
  evidenceApproved: number;
  evidenceTotal: number;
}

export interface Finding {
  checklistItemId: number;
  assessmentId: number;
  assessmentTitle: string;
  result: 'PASS' | 'FAIL';
  assessedAt: string;
  assessedByName: string | null;
}

export interface RequirementDetail {
  id: number;
  clauseRef: string;
  title: string;
  frameworkCode: string;
  frameworkName: string;
  frameworkVersion: string;
  status: RequirementStatus;
  coverage: number;
  lastAssessedAt: string | null;
  controls: MappedControl[];
  findings: Finding[];
  openGaps: { id: number; description: string; createdAt: string; actionId: number | null }[];
}

export const complianceApi = {
  frameworks: () => api.get<Framework[]>('/api/frameworks'),
  frameworkRequirements: (code: string) =>
    api.get<Requirement[]>(`/api/frameworks/${encodeURIComponent(code)}/requirements`),
  requirements: (framework: string) =>
    api.get<RequirementStatusRow[]>(`/api/requirements?framework=${encodeURIComponent(framework)}`),
  requirement: (id: number) => api.get<RequirementDetail>(`/api/requirements/${id}`),
  assessments: () => api.get<AssessmentSummary[]>('/api/assessments'),
  assessment: (id: number) => api.get<AssessmentSummary>(`/api/assessments/${id}`),
  createAssessment: (title: string, frameworkId: number) =>
    api.post<{ id: number }>('/api/assessments', { title, frameworkId }),
  checklist: (id: number) => api.get<ChecklistItem[]>(`/api/assessments/${id}/checklist`),
  record: (assessmentId: number, itemId: number, result: 'PASS' | 'FAIL') =>
    api.put<void>(`/api/assessments/${assessmentId}/checklist/${itemId}`, { result }),
  gaps: (page?: Page) => api.get<GapRow[]>(withPage('/api/assessments/gaps', page)),
};

// ---- Display helpers shared by the Compliance pages ----

export const REQUIREMENT_STATUS: Record<RequirementStatus, [string, StatusTone]> = {
  COVERED: ['Covered', 'success'],
  PARTIAL: ['Partial', 'warning'],
  GAP: ['Gap', 'danger'],
  NOT_ASSESSED: ['Not assessed', 'neutral'],
};

// Short tab label, e.g. "ISO/IEC 27001:2022".
export function frameworkLabel(f: { code: string; version: string }): string {
  return f.code === 'ISO27001' ? `ISO/IEC 27001:${f.version}` : `${f.code} ${f.version}`;
}

// Clause refs look like A.8.5. The domain is the first two parts (A.8).
export const DOMAIN_NAMES: Record<string, string> = {
  'A.5': 'Organizational',
  'A.6': 'People',
  'A.7': 'Physical',
  'A.8': 'Technological',
};

export function domainOf(clauseRef: string): string {
  return clauseRef.split('.').slice(0, 2).join('.');
}

// Covered counts fully, partial counts half.
export function readinessPercent(rows: { status: RequirementStatus }[]): number {
  if (rows.length === 0) return 0;
  const score = rows.reduce((sum, r) => sum + (r.status === 'COVERED' ? 1 : r.status === 'PARTIAL' ? 0.5 : 0), 0);
  return Math.round((score / rows.length) * 100);
}

export function progressPercent(a: { totalItems: number; assessedItems: number }): number {
  return a.totalItems === 0 ? 0 : Math.round((a.assessedItems / a.totalItems) * 100);
}

export function percentTone(percent: number): StatusTone {
  if (percent >= 80) return 'success';
  if (percent >= 50) return 'warning';
  return 'danger';
}
