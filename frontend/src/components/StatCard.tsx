import type { ReactNode } from 'react';
import type { StatusTone } from './StatusBadge';

interface StatCardProps {
  label: string;
  value: ReactNode;
  /** Small text under the value, e.g. "4 closed this week". */
  hint?: ReactNode;
  icon?: ReactNode;
  tone?: StatusTone;
  /** 0-100. Shows a progress bar under the value when given. */
  progress?: number;
  /** 'accent' shows a coloured bar beside a large value with the label under it (Gaps register). */
  variant?: 'default' | 'accent';
}

export default function StatCard({ label, value, hint, icon, tone = 'info', progress, variant = 'default' }: StatCardProps) {
  if (variant === 'accent') {
    return (
      <div className="ui-card ui-stat ui-stat-accent">
        <span className={`ui-stat-accent-bar ui-tone-${tone}`} aria-hidden="true" />
        <div>
          <div className="ui-stat-value">{value}</div>
          <span className="ui-stat-label">{label}</span>
        </div>
      </div>
    );
  }
  const percent = progress === undefined ? undefined : Math.max(0, Math.min(100, progress));
  return (
    <div className="ui-card ui-stat">
      <div className="ui-stat-head">
        <span className="ui-stat-label">{label}</span>
        {icon && <span className={`ui-stat-icon ui-tone-${tone}`}>{icon}</span>}
      </div>
      <div className="ui-stat-value">{value}</div>
      {percent !== undefined && (
        <div
          className="ui-progress"
          role="progressbar"
          aria-label={label}
          aria-valuenow={percent}
          aria-valuemin={0}
          aria-valuemax={100}
        >
          <span className={`ui-progress-bar ui-tone-${tone}`} style={{ width: `${percent}%` }} />
        </div>
      )}
      {hint && <p className="ui-stat-hint">{hint}</p>}
    </div>
  );
}
