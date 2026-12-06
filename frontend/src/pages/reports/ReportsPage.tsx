import { useEffect, useMemo, useState } from "react";
import { ApiError } from "../../api/client";
import type { Framework } from "../../api/client";
import {
  DOMAIN_NAMES,
  complianceApi,
  frameworkLabel,
} from "../../api/compliance";
import {
  chooseFramework,
  pickFramework,
  useChosenFramework,
} from "../../api/frameworkChoice";
import { downloadCsv, downloadPdf } from "../../api/exporting";
import type { Report } from "../../api/exporting";
import {
  PERIODS,
  REPORT_TITLES,
  REPORT_TYPES,
  barTone,
  periodLabel,
  periodRange,
  reportsApi,
} from "../../api/reports";
import type { PeriodKey, ReportData, ReportType } from "../../api/reports";
import { useAuth } from "../../auth/AuthContext";
import { ROLE_LABELS } from "../../auth/roles";
import Button from "../../components/Button";
import DataTable from "../../components/DataTable";
import type { Column } from "../../components/DataTable";
import FormField from "../../components/FormField";
import { CalendarIcon, PlusIcon } from "../../components/Icons";
import PageHeader from "../../components/PageHeader";
import ReadinessRing from "../../components/ReadinessRing";

type Format = "PDF" | "CSV";
type Row = (string | number)[];

// Readiness and gap reports are grouped by Annex A domain (A.5): show its name too.
const domainLabel = (key: string) =>
  DOMAIN_NAMES[key] ? `${DOMAIN_NAMES[key]} (${key})` : key;

const metricText = (value: number, total: number | null) =>
  total === null ? String(value) : `${value} / ${total}`;

export default function ReportsPage() {
  const { fullName, role } = useAuth();
  const [frameworks, setFrameworks] = useState<Framework[] | null>(null);
  const [type, setType] = useState<ReportType>("READINESS");
  const code = pickFramework(frameworks, useChosenFramework()) ?? "";
  const [period, setPeriod] = useState<PeriodKey>("30d");
  const [hidden, setHidden] = useState<Set<string>>(new Set());
  const [format, setFormat] = useState<Format>("PDF");
  // The last answer, tagged with the request it belongs to, so a stale one is never shown.
  const [loaded, setLoaded] = useState<{
    key: string;
    data: ReportData | null;
    error: string | null;
  } | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    let cancelled = false;
    complianceApi.frameworks().then(
      (list) => {
        if (cancelled) return;
        setFrameworks(list);
      },
      (err: unknown) =>
        !cancelled &&
        setError(
          err instanceof ApiError ? err.message : "Could not load frameworks.",
        ),
    );
    return () => {
      cancelled = true;
    };
  }, []);

  const { from, to } = useMemo(() => periodRange(period), [period]);

  useEffect(() => {
    if (!code) return;
    let cancelled = false;
    const key = `${type}|${code}|${from}|${to}`;
    reportsApi.get(type, code, from, to).then(
      (data) => !cancelled && setLoaded({ key, data, error: null }),
      (err: unknown) =>
        !cancelled &&
        setLoaded({
          key,
          data: null,
          error:
            err instanceof ApiError
              ? err.message
              : "Could not load the report.",
        }),
    );
    return () => {
      cancelled = true;
    };
  }, [type, code, from, to]);

  const framework = frameworks?.find((f) => f.code === code) ?? null;
  const fwLabel = framework ? frameworkLabel(framework) : "";
  const result =
    loaded?.key === `${type}|${code}|${from}|${to}` ? loaded : null;
  const current = result?.data ?? null;
  const loadError = result?.error ?? null;
  const shownError = error ?? loadError;
  const metrics = current?.metrics.filter((m) => !hidden.has(m.key)) ?? [];
  const byDomain = type === "READINESS" || type === "GAPS";
  const rows: Row[] = useMemo(
    () =>
      current?.rows.map((r) =>
        byDomain ? [domainLabel(String(r[0])), ...r.slice(1)] : r,
      ) ?? [],
    [current, byDomain],
  );
  const scope = type === "POLICIES" ? "All policies" : fwLabel;
  const subtitle = `${scope} · ${periodLabel(from, to)}`;
  const score =
    current?.score === null || current?.score === undefined
      ? null
      : Math.round(current.score);

  const columns: Column<Row>[] = (current?.head ?? []).map((header, i) => ({
    key: String(i),
    header,
    render: (row) => row[i],
  }));

  function toggle(key: string) {
    setHidden((prev) => {
      const next = new Set(prev);
      if (next.has(key)) next.delete(key);
      else next.add(key);
      return next;
    });
  }

  function report(): Report {
    return {
      title: REPORT_TITLES[type],
      fileName: `${type.toLowerCase()}-${type === "POLICIES" ? "all" : code}-${from}-to-${to}`,
      subtitle,
      summary: [
        ...(score !== null
          ? ([["Readiness (%)", score]] as [string, number][])
          : []),
        ...metrics.map((m): [string, string] => [
          m.label,
          metricText(m.value, m.total),
        ]),
      ],
      head: current?.head ?? [],
      body: rows,
    };
  }

  async function generate() {
    if (!current) return;
    if (format === "CSV") {
      downloadCsv(report());
      return;
    }
    setBusy(true);
    setError(null);
    try {
      await downloadPdf(
        report(),
        fullName ?? (role ? ROLE_LABELS[role] : "Unknown user"),
      );
    } catch {
      setError("Could not create the PDF.");
    } finally {
      setBusy(false);
    }
  }

  const max = Math.max(1, ...(current?.chart.map((b) => b.value) ?? [1]));
  const scaleMax = type === "READINESS" ? 100 : max;

  return (
    <>
      <PageHeader
        title="Reports"
        subtitle="Generate and export audit-readiness reports"
        actions={
          <Button
            icon={<PlusIcon size={16} />}
            onClick={generate}
            disabled={!current || busy}
          >
            {busy ? "Preparing PDF..." : "Generate report"}
          </Button>
        }
      />

      {shownError && (
        <div className="error" role="alert">
          {shownError}
        </div>
      )}

      <div className="rpt-layout">
        <section
          className="ui-card rpt-builder"
          aria-labelledby="rpt-builder-title"
        >
          <h2 id="rpt-builder-title" className="rpt-card-title">
            Report builder
          </h2>
          <FormField label="Report type">
            {(props) => (
              <span className="rpt-select">
                <select
                  {...props}
                  value={type}
                  onChange={(e) => {
                    setType(e.target.value as ReportType);
                    setHidden(new Set());
                  }}
                >
                  {REPORT_TYPES.map((t) => (
                    <option key={t} value={t}>
                      {REPORT_TITLES[t]}
                    </option>
                  ))}
                </select>
              </span>
            )}
          </FormField>
          <FormField
            label="Framework"
            hint={
              type === "POLICIES"
                ? "Policies are not tied to one framework, so the register lists them all."
                : undefined
            }
          >
            {(props) => (
              <span className="rpt-select">
                <select
                  {...props}
                  value={code}
                  onChange={(e) => chooseFramework(e.target.value)}
                  disabled={!frameworks || type === "POLICIES"}
                >
                  {!frameworks && <option value="">Loading...</option>}
                  {frameworks?.map((f) => (
                    <option key={f.code} value={f.code}>
                      {frameworkLabel(f)}
                    </option>
                  ))}
                </select>
              </span>
            )}
          </FormField>
          <FormField label="Period">
            {(props) => (
              <span className="rpt-select rpt-select-icon">
                <CalendarIcon size={16} />
                <select
                  {...props}
                  value={period}
                  onChange={(e) => setPeriod(e.target.value as PeriodKey)}
                >
                  {PERIODS.map((p) => (
                    <option key={p.key} value={p.key}>
                      {p.label}
                    </option>
                  ))}
                </select>
              </span>
            )}
          </FormField>

          <fieldset className="rpt-fieldset">
            <legend className="rpt-legend">Include</legend>
            {!current && <p className="muted">Loading...</p>}
            {current?.metrics.map((m) => (
              <label key={m.key} className="rpt-check">
                <input
                  type="checkbox"
                  checked={!hidden.has(m.key)}
                  onChange={() => toggle(m.key)}
                />
                {m.label}
              </label>
            ))}
          </fieldset>

          <fieldset className="rpt-fieldset">
            <legend className="rpt-legend">Format</legend>
            <div className="rpt-formats">
              {(["PDF", "CSV"] as Format[]).map((f) => (
                <button
                  key={f}
                  type="button"
                  className={f === format ? "rpt-format active" : "rpt-format"}
                  aria-pressed={f === format}
                  onClick={() => setFormat(f)}
                >
                  {f}
                </button>
              ))}
            </div>
          </fieldset>
        </section>

        <div className="rpt-main">
          <section
            className="ui-card rpt-preview"
            aria-labelledby="rpt-preview-title"
            aria-busy={!current || undefined}
          >
            <div className="rpt-preview-head">
              <div>
                <h2 id="rpt-preview-title" className="rpt-preview-title">
                  {REPORT_TITLES[type]}
                </h2>
                <p className="rpt-preview-sub">{subtitle}</p>
              </div>
              <span className="rpt-badge">
                <span className="shell-dot" />
                Preview
              </span>
            </div>

            {!current && !loadError && (
              <p className="muted rpt-loading">Loading...</p>
            )}
            {current && (
              <div
                className={
                  type === "READINESS" ? "rpt-body rpt-body-ring" : "rpt-body"
                }
              >
                {type === "READINESS" && (
                  <ReadinessRing
                    percent={score}
                    size={150}
                    className="rpt-ring"
                  />
                )}
                <dl className="rpt-stats">
                  {metrics.map((m) => (
                    <div key={m.key}>
                      <dt>{m.label}</dt>
                      <dd>{metricText(m.value, m.total)}</dd>
                    </div>
                  ))}
                </dl>
                <div
                  className="rpt-bars"
                  role="img"
                  aria-label={current.chart
                    .map(
                      (b) =>
                        `${byDomain ? domainLabel(b.label) : b.label}: ${b.value}${type === "READINESS" ? "%" : ""}`,
                    )
                    .join(", ")}
                >
                  {current.chart.map((b) => (
                    <div
                      key={b.key}
                      className="rpt-bar"
                      title={`${byDomain ? domainLabel(b.label) : b.label}: ${b.value}${type === "READINESS" ? "%" : ""}`}
                    >
                      <span className="rpt-bar-track">
                        <span
                          className={`rpt-bar-fill rpt-tone-${barTone(type, b)}`}
                          style={{
                            height: `${Math.max(b.value > 0 ? 4 : 0, (b.value / scaleMax) * 100)}%`,
                          }}
                        />
                      </span>
                      <span className="rpt-bar-label">{b.label}</span>
                    </div>
                  ))}
                </div>
              </div>
            )}
          </section>

          <DataTable
            label={REPORT_TITLES[type]}
            columns={
              columns.length
                ? columns
                : [{ key: "x", header: "Report", render: () => "" }]
            }
            rows={rows}
            rowKey={(row) => String(row[0])}
            loading={!current && !loadError}
            error={loadError}
            emptyText="No data for this report yet."
          />
        </div>
      </div>
    </>
  );
}
