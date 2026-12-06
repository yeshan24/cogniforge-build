interface ReadinessRingProps {
  /** 0-100, or null while loading. */
  percent: number | null;
  /** Width and height in pixels. */
  size?: number;
  className?: string;
}

/** The readiness donut used by the dashboard and the reports preview. */
export default function ReadinessRing({ percent, size = 176, className }: ReadinessRingProps) {
  const radius = 80;
  const circumference = 2 * Math.PI * radius;
  const value = Math.max(0, Math.min(100, percent ?? 0));
  return (
    <div
      className={className ? `dash-ring ${className}` : 'dash-ring'}
      role="img"
      aria-label={percent === null ? 'Readiness loading' : `Readiness ${value}%`}
    >
      <svg viewBox="0 0 200 200" width={size} height={size} aria-hidden="true">
        <circle className="dash-ring-track" cx="100" cy="100" r={radius} />
        <circle
          className="dash-ring-value"
          cx="100"
          cy="100"
          r={radius}
          strokeDasharray={`${(value / 100) * circumference} ${circumference}`}
          transform="rotate(-90 100 100)"
        />
      </svg>
      <span className="dash-ring-label">
        <strong>{percent === null ? '–' : `${value}%`}</strong>
        <span>readiness</span>
      </span>
    </div>
  );
}
