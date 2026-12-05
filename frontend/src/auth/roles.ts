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
