import type { ReactNode } from 'react';
import type { Role } from '../api/client';
import { AUDIT_READERS, USER_ADMINS } from '../auth/roles';
import {
  ChartIcon,
  ClockIcon,
  DashIcon,
  FileIcon,
  FolderCheckIcon,
  LayersIcon,
  ListCheckIcon,
  ShieldIcon,
  UsersIcon,
} from './Icons';

export interface NavItem {
  label: string;
  path: string;
  icon: ReactNode;
  /** Breadcrumb trail after "CogniForge". */
  crumbs: string[];
  /** Leave out to allow every signed-in role. */
  allowedRoles?: Role[];
  /** Other paths that should highlight this item (sub-pages). */
  matches?: string[];
}

export interface NavSection {
  title: string;
  items: NavItem[];
}

// The sidebar, the breadcrumbs and the route guards all read this one list.
export const NAV_SECTIONS: NavSection[] = [
  {
    title: 'OVERVIEW',
    items: [
      { label: 'Dashboard', path: '/dashboard', icon: <DashIcon />, crumbs: ['Security Readiness Dashboard'] },
    ],
  },
  {
    title: 'COMPLIANCE',
    items: [
      { label: 'Compliance', path: '/compliance', icon: <ShieldIcon />, crumbs: ['Compliance'], matches: ['/frameworks'] },
      { label: 'Control Library', path: '/controls', icon: <LayersIcon />, crumbs: ['Control Library'] },
      { label: 'Policies & Docs', path: '/policies', icon: <FileIcon />, crumbs: ['Policies & Docs'] },
      { label: 'Evidence', path: '/evidence', icon: <FolderCheckIcon />, crumbs: ['Security Evidence'] },
      { label: 'Actions', path: '/actions', icon: <ListCheckIcon />, crumbs: ['Actions'] },
    ],
  },
  {
    title: 'INSIGHTS',
    items: [{ label: 'Reports', path: '/reports', icon: <ChartIcon />, crumbs: ['Reports'] }],
  },
  {
    title: 'ADMIN',
    items: [
      {
        label: 'Users & Access',
        path: '/users',
        icon: <UsersIcon />,
        crumbs: ['Users & Access'],
        // Same rule as /api/admin/** in SecurityConfig.
        allowedRoles: USER_ADMINS,
      },
      {
        label: 'Activity Log',
        path: '/activity-log',
        icon: <ClockIcon />,
        crumbs: ['Activity Log'],
        // Same rule as GET /api/audit in AuditController.
        allowedRoles: AUDIT_READERS,
      },
    ],
  },
];

// Pages that are reached from a nav item but are not in the sidebar themselves.
const EXTRA_CRUMBS: Record<string, string[]> = {
  '/frameworks': ['Compliance', 'Frameworks'],
  '/compliance/gaps': ['Compliance', 'Gaps'],
  '/controls/new': ['Control Library', 'New control'],
  '/controls/mapping': ['Control Library', 'Mapping matrix'],
  '/policies/new': ['Policies & Docs', 'Upload'],
  '/policies/approvals': ['Policies & Docs', 'Approvals'],
  '/evidence/new': ['Evidence', 'Upload'],
  '/profile': ['Profile & Settings'],
};

// Sub-pages with an id in the path.
const PATTERN_CRUMBS: [RegExp, string[]][] = [
  [/^\/compliance\/assessments\/\d+$/, ['Compliance', 'Assessment']],
  [/^\/compliance\/requirements\/\d+$/, ['Compliance', 'Requirement']],
  [/^\/controls\/\d+\/edit$/, ['Control Library', 'Edit control']],
  [/^\/controls\/\d+$/, ['Control Library', 'Control details']],
  [/^\/policies\/\d+\/versions\/new$/, ['Policies & Docs', 'New version']],
  [/^\/policies\/\d+$/, ['Policies & Docs', 'Document details']],
  [/^\/evidence\/\d+$/, ['Evidence', 'Evidence details']],
];

export const NAV_ITEMS: NavItem[] = NAV_SECTIONS.flatMap((section) => section.items);

export function canSee(item: NavItem, role: Role | null): boolean {
  return !item.allowedRoles || (role !== null && item.allowedRoles.includes(role));
}

export function crumbsFor(pathname: string): string[] {
  return EXTRA_CRUMBS[pathname] ?? PATTERN_CRUMBS.find(([re]) => re.test(pathname))?.[1] ?? NAV_ITEMS.find((item) => item.path === pathname)?.crumbs ?? [];
}

export function isActive(item: NavItem, pathname: string): boolean {
  return [item.path, ...(item.matches ?? [])].some(
    (path) => pathname === path || pathname.startsWith(`${path}/`),
  );
}
