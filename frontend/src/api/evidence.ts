import { api, withPage, apiBlob } from './client';
import type { Page } from './client';
import type { StatusTone } from '../components/StatusBadge';

// Display statuses. EXPIRING and EXPIRED are worked out on the server from the valid-until date.
export type EvidenceStatus = 'SUBMITTED' | 'APPROVED' | 'EXPIRING' | 'EXPIRED' | 'REJECTED';

export type EvidenceType =
  | 'REVIEW'
  | 'REPORT'
  | 'LOG'
  | 'TEST_RESULT'
  | 'REGISTER'
  | 'ASSESSMENT'
  | 'RECORD'
  | 'POLICY'
  | 'CONFIGURATION'
  | 'OTHER';

export interface EvidenceSummary {
  id: number;
  title: string;
  evidenceType: EvidenceType;
  controlId: number;
  controlCode: string;
  policyId: number | null;
  policyTitle: string | null;
  submittedBy: string;
  fileName: string | null;
  fileSize: number | null;
  collectedOn: string;
  validUntil: string;
  status: EvidenceStatus;
}

export interface EvidenceDetail extends EvidenceSummary {
  controlName: string;
  notes: string | null;
  /** The signed-in user submitted it, so the server refuses their review. */
  mine: boolean;
  submittedAt: string;
  fileUploadedAt: string | null;
  reviewStatus: 'SUBMITTED' | 'APPROVED' | 'REJECTED';
  reviewer: string | null;
  reviewComment: string | null;
  reviewedAt: string | null;
}

export interface NewEvidenceInput {
  controlId: number;
  title: string;
  evidenceType: EvidenceType;
  collectedOn: string;
  validUntil: string;
  policyId: number | null;
  notes: string | null;
}

export type EvidenceDecision = 'APPROVED' | 'REJECTED';

function fileForm(file: File): FormData {
  const form = new FormData();
  form.append('file', file);
  return form;
}

export const evidenceApi = {
  list: (page?: Page) => api.get<EvidenceSummary[]>(withPage('/api/evidence', page)),
  get: (id: number) => api.get<EvidenceDetail>(`/api/evidence/${id}`),
  submit: (input: NewEvidenceInput) => api.post<{ id: number }>('/api/evidence', input),
  uploadFile: (id: number, file: File) => api.post<void>(`/api/evidence/${id}/file`, fileForm(file)),
  downloadFile: (id: number) => apiBlob(`/api/evidence/${id}/file`),
  review: (id: number, decision: EvidenceDecision, comment: string | null) =>
    api.put<void>(`/api/evidence/${id}/review`, { decision, comment }),
};

// ---- Display helpers shared by the Evidence pages ----

// Must match EvidenceFileStore on the server.
export const ALLOWED_EXTENSIONS = ['pdf', 'png', 'csv', 'xlsx', 'docx'];
export const ACCEPT = ALLOWED_EXTENSIONS.map((e) => `.${e}`).join(',');
export const MAX_FILE_BYTES = 25 * 1024 * 1024;

export function fileProblem(file: File): string | null {
  const ext = fileExtension(file.name).toLowerCase();
  if (!ALLOWED_EXTENSIONS.includes(ext)) return 'Use a PDF, PNG, CSV, XLSX or DOCX file.';
  if (file.size > MAX_FILE_BYTES) return 'The file is larger than 25 MB.';
  if (file.size === 0) return 'The file is empty.';
  return null;
}

export function fileExtension(name: string): string {
  const dot = name.lastIndexOf('.');
  return dot < 0 ? '' : name.slice(dot + 1);
}

export function formatSize(bytes: number): string {
  if (bytes < 1024) return `${bytes} B`;
  if (bytes < 1024 * 1024) return `${Math.round(bytes / 1024)} KB`;
  return `${(bytes / (1024 * 1024)).toFixed(1)} MB`;
}

/** "PDF · 2.4 MB", or a note when no file is attached yet. */
export function fileMeta(e: { fileName: string | null; fileSize: number | null }): string {
  if (!e.fileName) return 'No file attached';
  const ext = fileExtension(e.fileName).toUpperCase();
  return e.fileSize !== null ? `${ext} · ${formatSize(e.fileSize)}` : ext;
}

export const EVIDENCE_TYPE_LABELS: Record<EvidenceType, string> = {
  REVIEW: 'Review record',
  REPORT: 'Report',
  LOG: 'Log export',
  TEST_RESULT: 'Test result',
  REGISTER: 'Register',
  ASSESSMENT: 'Assessment',
  RECORD: 'Record',
  POLICY: 'Policy document',
  CONFIGURATION: 'Configuration',
  OTHER: 'Other',
};

export const EVIDENCE_TYPES = Object.keys(EVIDENCE_TYPE_LABELS) as EvidenceType[];

export const EVIDENCE_STATUS_LABELS: Record<EvidenceStatus, string> = {
  SUBMITTED: 'In review',
  APPROVED: 'Approved',
  EXPIRING: 'Expiring',
  EXPIRED: 'Expired',
  REJECTED: 'Rejected',
};

export const EVIDENCE_STATUS_TONES: Record<EvidenceStatus, StatusTone> = {
  SUBMITTED: 'info',
  APPROVED: 'success',
  EXPIRING: 'warning',
  EXPIRED: 'danger',
  REJECTED: 'danger',
};

// The list tabs. Expired evidence is grouped with expiring, as both need new evidence.
export type EvidenceFilter = 'ALL' | 'APPROVED' | 'SUBMITTED' | 'EXPIRING' | 'REJECTED';

export const EVIDENCE_FILTERS: [EvidenceFilter, string][] = [
  ['ALL', 'All'],
  ['APPROVED', 'Approved'],
  ['SUBMITTED', 'In review'],
  ['EXPIRING', 'Expiring'],
  ['REJECTED', 'Rejected'],
];

export function matchesFilter(status: EvidenceStatus, filter: EvidenceFilter): boolean {
  if (filter === 'ALL') return true;
  if (filter === 'EXPIRING') return status === 'EXPIRING' || status === 'EXPIRED';
  return status === filter;
}

/** Valid-until only matters once evidence is approved; the design shows a dash otherwise. */
export function showsExpiry(status: EvidenceStatus): boolean {
  return status === 'APPROVED' || status === 'EXPIRING' || status === 'EXPIRED';
}

/** "Nimali Rathnayake" becomes "Nimali R.", as in the design. */
export function shortName(name: string): string {
  const parts = name.trim().split(/\s+/);
  return parts.length > 1 ? `${parts[0]} ${parts[parts.length - 1].charAt(0)}.` : name;
}

/** yyyy-MM-dd for today plus a number of years, in local time. */
export function isoDate(addYears = 0): string {
  const d = new Date();
  d.setFullYear(d.getFullYear() + addYears);
  const pad = (n: number) => String(n).padStart(2, '0');
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`;
}
