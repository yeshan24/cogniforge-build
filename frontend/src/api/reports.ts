import { api } from './client';
import type { StatusTone } from '../components/StatusBadge';

export const REPORT_TYPES = ['READINESS', 'CONTROLS', 'EVIDENCE', 'GAPS', 'POLICIES'] as const;
export type ReportType = (typeof REPORT_TYPES)[number];

export const REPORT_TITLES: Record<ReportType, string> = {
  READINESS: 'Security Readiness Summary',
  CONTROLS: 'Control Status Report',
  EVIDENCE: 'Evidence Status & Expiry',
  GAPS: 'Gap & Action Register',
  POLICIES: 'Policy Register',
};

/** A headline figure; total is set when the value reads "x / y". */
export interface ReportMetric {
  key: string;
  label: string;
  value: number;
  total: number | null;
}

/** One chart bar: a status or an Annex A domain (A.5) with its count or percent. */
export interface ReportBar {
  key: string;
  label: string;
  value: number;
}

/** Server-side totals and grouped counts for one report (see ReportService). */
export interface ReportData {
  type: ReportType;
  framework: string;
  from: string;
  to: string;
  /** Readiness only. */
  score: number | null;
  metrics: ReportMetric[];
  chart: ReportBar[];
  head: string[];
  rows: (string | number)[][];
}

export const reportsApi = {
  get: (type: ReportType, framework: string, from: string, to: string) =>
    api.get<ReportData>(
      `/api/reports/${type.toLowerCase()}?${new URLSearchParams({ framework, from, to }).toString()}`,
    ),
};

export const PERIODS = [
  { key: '7d', label: 'Last 7 days' },
  { key: '30d', label: 'Last 30 days' },
  { key: '90d', label: 'Last 90 days' },
  { key: '12m', label: 'Last 12 months' },
  { key: 'ytd', label: 'Year to date' },
] as const;
export type PeriodKey = (typeof PERIODS)[number]['key'];

/** Local calendar date as YYYY-MM-DD. */
export function isoDate(date: Date): string {
  const pad = (n: number) => String(n).padStart(2, '0');
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}`;
}

export function periodRange(key: PeriodKey, today = new Date()): { from: string; to: string } {
  const from = new Date(today);
  if (key === '7d') from.setDate(from.getDate() - 7);
  else if (key === '30d') from.setDate(from.getDate() - 30);
  else if (key === '90d') from.setDate(from.getDate() - 90);
  else if (key === '12m') from.setFullYear(from.getFullYear() - 1);
  else from.setMonth(0, 1);
  return { from: isoDate(from), to: isoDate(today) };
}

/** "20 Sep – 20 Oct 2026", with both years when they differ. */
export function periodLabel(from: string, to: string): string {
  const a = new Date(`${from}T00:00:00`);
  const b = new Date(`${to}T00:00:00`);
  const day = (d: Date) => d.toLocaleDateString('en-GB', { day: '2-digit', month: 'short' });
  return a.getFullYear() === b.getFullYear()
    ? `${day(a)} – ${day(b)} ${b.getFullYear()}`
    : `${day(a)} ${a.getFullYear()} – ${day(b)} ${b.getFullYear()}`;
}

const STATUS_TONES: Record<string, StatusTone> = {
  PLANNED: 'neutral',
  EFFECTIVE: 'success',
  NEEDS_REVIEW: 'warning',
  INEFFECTIVE: 'danger',
  SUBMITTED: 'info',
  APPROVED: 'success',
  PUBLISHED: 'success',
  EXPIRING: 'warning',
  EXPIRED: 'danger',
  REJECTED: 'danger',
  DRAFT: 'neutral',
  IN_REVIEW: 'info',
  CHANGES_REQUESTED: 'warning',
};

/** Bar colour: readiness bars by percent (as on the dashboard), open gaps in red, statuses by meaning. */
export function barTone(type: ReportType, bar: ReportBar): StatusTone {
  if (type === 'READINESS') return bar.value >= 70 ? 'success' : bar.value >= 40 ? 'warning' : 'danger';
  if (type === 'GAPS') return 'danger';
  return STATUS_TONES[bar.key] ?? 'neutral';
}
