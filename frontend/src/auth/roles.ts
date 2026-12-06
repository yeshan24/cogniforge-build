import type { Role } from '../api/client';

// Display names. Kept as a map so acronyms (IT) are not lower-cased.
export const ROLE_LABELS: Record<Role, string> = {
  SECURITY_MANAGER: 'Security Manager',
  SECURITY_OFFICER: 'Security Officer',
  IT_ADMINISTRATOR: 'IT Administrator',
  COMPLIANCE_OFFICER: 'Compliance Officer',
  INTERNAL_ASSESSOR: 'Internal Assessor',
  EXECUTIVE_REVIEWER: 'Executive Reviewer',
};

// Must match WRITERS in ControlController and ControlMappingController on the server.
export const CONTROL_WRITERS: Role[] = ['SECURITY_MANAGER', 'SECURITY_OFFICER'];

export function canWriteControls(role: Role | null): boolean {
  return role !== null && CONTROL_WRITERS.includes(role);
}

// Must match WRITERS in ActionController on the server (create and status changes).
export const ACTION_WRITERS: Role[] = ['SECURITY_MANAGER', 'SECURITY_OFFICER'];

export function canWriteActions(role: Role | null): boolean {
  return role !== null && ACTION_WRITERS.includes(role);
}

// Must match WRITERS in PolicyController on the server (create, new version, submit, link controls).
export const POLICY_WRITERS: Role[] = ['SECURITY_MANAGER', 'SECURITY_OFFICER'];

export function canWritePolicies(role: Role | null): boolean {
  return role !== null && POLICY_WRITERS.includes(role);
}

// Must match REVIEWERS in PolicyController on the server (review and publish).
export const POLICY_REVIEWERS: Role[] = ['SECURITY_MANAGER', 'EXECUTIVE_REVIEWER'];

export function canReviewPolicies(role: Role | null): boolean {
  return role !== null && POLICY_REVIEWERS.includes(role);
}

// Must match WRITERS in AssessmentController on the server (run assessments, record results).
export const ASSESSMENT_WRITERS: Role[] = ['SECURITY_MANAGER', 'SECURITY_OFFICER', 'INTERNAL_ASSESSOR'];

export function canWriteAssessments(role: Role | null): boolean {
  return role !== null && ASSESSMENT_WRITERS.includes(role);
}

// Must match WRITERS in FrameworkController on the server (custom frameworks only).
export const FRAMEWORK_WRITERS: Role[] = ASSESSMENT_WRITERS;

export function canWriteFrameworks(role: Role | null): boolean {
  return role !== null && FRAMEWORK_WRITERS.includes(role);
}

// Must match WRITERS in EvidenceController on the server (submit, upload and replace files).
export const EVIDENCE_WRITERS: Role[] = ['SECURITY_MANAGER', 'SECURITY_OFFICER'];

export function canWriteEvidence(role: Role | null): boolean {
  return role !== null && EVIDENCE_WRITERS.includes(role);
}

// Must match the review rule in EvidenceController on the server.
export const EVIDENCE_REVIEWERS: Role[] = ['INTERNAL_ASSESSOR', 'SECURITY_MANAGER'];

export function canReviewEvidence(role: Role | null): boolean {
  return role !== null && EVIDENCE_REVIEWERS.includes(role);
}

// Must match the /api/admin/** rule in SecurityConfig on the server (list, invite, activate, deactivate).
export const USER_ADMINS: Role[] = ['IT_ADMINISTRATOR'];

// Must match AuditController on the server (GET /api/audit).
export const AUDIT_READERS: Role[] = ['IT_ADMINISTRATOR', 'SECURITY_MANAGER'];
