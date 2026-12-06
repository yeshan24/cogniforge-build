import { api, withPage } from './client';
import type { Page, Role } from './client';

/** One audit event, exactly as GET /api/audit returns it. */
export interface AuditEntry {
  id: number;
  time: string;
  actorUserId: number | null;
  /**
   * The actor's name and email as they were when the event was written (not the current account);
   * null when nobody was signed in, e.g. a failed sign-in. actorUserId links to the account.
   */
  actorName: string | null;
  actorEmail: string | null;
  actorRole: Role | null;
  eventType: string;
  targetType: string | null;
  targetId: string | null;
  outcome: 'SUCCESS' | 'FAILURE';
  detail: string | null;
}

export interface AuditFilters {
  type?: string;
  actor?: number;
  /** ISO instants; `to` is exclusive. */
  from?: string;
  to?: string;
  q?: string;
}

// Must match AuditEventType on the server.
export const AUDIT_EVENT_LABELS: Record<string, string> = {
  'auth.login.succeeded': 'Signed in',
  'auth.login.failed': 'Failed sign-in',
  'auth.logout': 'Signed out',
  'auth.logout_all': 'Signed out everywhere',
  'auth.password.changed': 'Changed password',
  'auth.session.revoked': 'Revoked a session',
  'user.invited': 'Invited user',
  'user.activated': 'Activated user',
  'user.deactivated': 'Deactivated user',
  'user.role_assigned': 'Assigned role',
  'control.created': 'Created control',
  'control.changed': 'Changed control',
  'control.deleted': 'Deleted control',
  'mapping.saved': 'Saved mapping',
  'policy.submitted': 'Submitted policy',
  'policy.reviewed': 'Reviewed policy',
  'policy.published': 'Published policy',
  'evidence.submitted': 'Submitted evidence',
  'evidence.reviewed': 'Reviewed evidence',
  'evidence.file.uploaded': 'Uploaded evidence file',
  'evidence.file.downloaded': 'Downloaded evidence file',
  'action.created': 'Created action',
  'action.status_changed': 'Changed action status',
  'assessment.created': 'Created assessment',
  'assessment.result_recorded': 'Recorded assessment result',
  'framework.created': 'Created framework',
  'framework.edited': 'Edited framework',
  'framework.archived': 'Archived framework',
  'framework.imported': 'Imported requirements',
  'report.generated': 'Generated report',
};

export const auditEventLabel = (type: string) => AUDIT_EVENT_LABELS[type] ?? type;

/** What the event was about: the server's detail, else its target type and id. */
export function auditObject(e: AuditEntry): string {
  if (e.detail) return e.detail;
  if (e.targetType) return e.targetId ? `${e.targetType} ${e.targetId}` : e.targetType;
  return '';
}

function query(filters: AuditFilters): string {
  const params = new URLSearchParams();
  Object.entries(filters).forEach(([key, value]) => {
    if (value !== undefined && value !== '') params.set(key, String(value));
  });
  const s = params.toString();
  return s ? `/api/audit?${s}` : '/api/audit';
}

export const auditApi = {
  list: (filters: AuditFilters, page?: Page) => api.get<AuditEntry[]>(withPage(query(filters), page)),
};
