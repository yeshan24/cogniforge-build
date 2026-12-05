import type { ReactNode } from 'react';

export type StatusTone = 'success' | 'warning' | 'danger' | 'info' | 'neutral';

interface StatusBadgeProps {
  tone?: StatusTone;
  /** Show the small coloured dot before the text. */
  dot?: boolean;
  children: ReactNode;
}

export default function StatusBadge({ tone = 'neutral', dot = true, children }: StatusBadgeProps) {
  return (
    <span className={`ui-status ui-status-${tone}`}>
      {dot && <span className="ui-status-dot" aria-hidden="true" />}
      {children}
    </span>
  );
}
