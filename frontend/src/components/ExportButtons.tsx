import { useState } from 'react';
import { downloadCsv, downloadPdf } from '../api/exporting';
import type { Report } from '../api/exporting';
import { useAuth } from '../auth/AuthContext';
import { ROLE_LABELS } from '../auth/roles';
import Button from './Button';
import { DownloadIcon } from './Icons';

interface ExportButtonsProps {
  /** e.g. "Export register". The PDF button reads "<label> (PDF)". */
  label: string;
  /** Builds the report when a button is pressed, so it always has the rows on screen. */
  report: () => Report;
  disabled?: boolean;
}

/** "Export … (PDF)" and "CSV" buttons. Both files are built in the browser. */
export default function ExportButtons({ label, report, disabled }: ExportButtonsProps) {
  const { fullName, role } = useAuth();
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  async function pdf() {
    setBusy(true);
    setError(null);
    try {
      await downloadPdf(report(), fullName ?? (role ? ROLE_LABELS[role] : 'Unknown user'));
    } catch {
      setError('Could not create the PDF.');
    } finally {
      setBusy(false);
    }
  }

  return (
    <>
      <Button variant="outline" icon={<DownloadIcon size={16} />} onClick={pdf} disabled={disabled || busy}>
        {busy ? 'Preparing PDF...' : `${label} (PDF)`}
      </Button>
      <Button variant="outline" onClick={() => downloadCsv(report())} disabled={disabled} aria-label={`${label} as CSV`}>
        CSV
      </Button>
      {error && (
        <span className="ui-field-error" role="alert">
          {error}
        </span>
      )}
    </>
  );
}
