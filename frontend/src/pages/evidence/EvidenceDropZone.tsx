import { useState } from 'react';
import type { DragEvent } from 'react';
import { ACCEPT } from '../../api/evidence';
import { UploadIcon } from '../../components/Icons';

interface Props {
  onFile: (file: File) => void;
  /** The one-line strip on the list page; otherwise the tall box on the upload form. */
  compact?: boolean;
  /** Shown in place of the prompt once a file is chosen. */
  chosen?: string | null;
  invalid?: boolean;
}

// Drag and drop or click to browse. Only the first file is used.
export default function EvidenceDropZone({ onFile, compact = false, chosen = null, invalid = false }: Props) {
  const [over, setOver] = useState(false);

  function handleDrop(event: DragEvent<HTMLLabelElement>) {
    event.preventDefault();
    setOver(false);
    const file = event.dataTransfer.files[0];
    if (file) onFile(file);
  }

  const classes = ['evd-drop', compact ? 'evd-drop-compact' : 'evd-drop-tall', over && 'evd-drop-over', invalid && 'evd-drop-invalid']
    .filter(Boolean)
    .join(' ');

  return (
    <label
      className={classes}
      onDragOver={(e) => {
        e.preventDefault();
        setOver(true);
      }}
      onDragLeave={() => setOver(false)}
      onDrop={handleDrop}
    >
      <span className="evd-drop-icon">
        <UploadIcon size={20} />
      </span>
      {compact ? (
        <span className="evd-drop-text">
          <strong>
            Drag &amp; drop evidence here, or <span className="evd-drop-link">browse files</span>
          </strong>
          <span>PDF, PNG, CSV, XLSX, DOCX · up to 25 MB · link to a control and policy on upload</span>
        </span>
      ) : (
        <span className="evd-drop-text">
          <strong>{chosen ?? 'Drag & drop files, or browse'}</strong>
          <span>{chosen ? 'Click or drop another file to change it' : 'PDF, PNG, CSV, XLSX, DOCX · up to 25 MB'}</span>
        </span>
      )}
      <input
        type="file"
        className="pol-drop-input"
        accept={ACCEPT}
        aria-label="Evidence file"
        onChange={(e) => {
          const file = e.target.files?.[0];
          if (file) onFile(file);
          e.target.value = '';
        }}
      />
    </label>
  );
}
