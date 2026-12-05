import { saveBlob } from './client';

/** One cell of an exported table. */
export type Cell = string | number | null | undefined;

/** A report or register to export. The same data feeds the PDF and the CSV. */
export interface Report {
  /** Shown in the PDF header, e.g. "Policy register". */
  title: string;
  /** File name without extension, e.g. "policy-register". */
  fileName: string;
  /** Optional line under the title, e.g. the active filter. */
  subtitle?: string;
  /** Optional label/value pairs printed above the table, e.g. headline metrics. */
  summary?: [string, Cell][];
  head: string[];
  body: Cell[][];
}

const APP_NAME = 'CogniForge';

const text = (value: Cell) => (value === null || value === undefined ? '' : String(value));

/**
 * CSV with every cell quoted. A cell that a spreadsheet would run as a formula
 * (starting with = + - @ or a tab/CR) gets a leading apostrophe (CSV injection).
 */
export function toCsv(rows: Cell[][]): string {
  const cell = (value: Cell) => {
    let t = text(value);
    if (/^[=+\-@\t\r]/.test(t)) t = `'${t}`;
    return `"${t.replace(/"/g, '""')}"`;
  };
  return rows.map((row) => row.map(cell).join(',')).join('\r\n');
}

export function downloadCsv(report: Report): void {
  const rows: Cell[][] = [...(report.summary ?? []), ...(report.summary?.length ? [[]] : []), report.head, ...report.body];
  // The BOM makes Excel read the file as UTF-8.
  saveBlob(new Blob(['﻿', toCsv(rows)], { type: 'text/csv;charset=utf-8' }), `${report.fileName}.csv`);
}

function stamp(date: Date): string {
  return date.toLocaleString('en-GB', {
    day: '2-digit',
    month: 'short',
    year: 'numeric',
    hour: '2-digit',
    minute: '2-digit',
  });
}

/**
 * Builds the PDF in the browser with jsPDF and jspdf-autotable (both MIT). Nothing leaves the
 * browser. The libraries are loaded on first use so they stay out of the main bundle.
 * Every page carries the CogniForge name, the title, the date and time, the user and a page number.
 */
export async function downloadPdf(report: Report, userName: string): Promise<void> {
  const [{ jsPDF }, { autoTable }] = await Promise.all([import('jspdf'), import('jspdf-autotable')]);
  const landscape = report.head.length > 5;
  const doc = new jsPDF({ orientation: landscape ? 'landscape' : 'portrait', unit: 'pt', format: 'a4' });
  const pageWidth = doc.internal.pageSize.getWidth();
  const pageHeight = doc.internal.pageSize.getHeight();
  const margin = 40;
  const generated = `Generated ${stamp(new Date())} by ${userName}`;
  const primary: [number, number, number] = [43, 80, 230];
  const muted: [number, number, number] = [91, 102, 120];

  doc.setProperties({ title: `${report.title} · ${APP_NAME}`, author: userName, creator: APP_NAME });

  const drawHeader = () => {
    doc.setFillColor(...primary);
    doc.rect(0, 0, pageWidth, 6, 'F');
    doc.setFont('helvetica', 'bold');
    doc.setFontSize(10);
    doc.setTextColor(...primary);
    doc.text(APP_NAME, margin, 28);
    doc.setFont('helvetica', 'normal');
    doc.setTextColor(...muted);
    doc.text(generated, pageWidth - margin, 28, { align: 'right' });
    doc.setFont('helvetica', 'bold');
    doc.setFontSize(16);
    doc.setTextColor(15, 23, 42);
    doc.text(report.title, margin, 52);
    doc.setDrawColor(228, 232, 239);
    doc.line(margin, 64, pageWidth - margin, 64);
  };

  let y = 84;
  drawHeader();
  if (report.subtitle) {
    doc.setFont('helvetica', 'normal');
    doc.setFontSize(10);
    doc.setTextColor(...muted);
    doc.text(report.subtitle, margin, y);
    y += 16;
  }
  if (report.summary?.length) {
    autoTable(doc, {
      startY: y,
      margin: { top: 80, left: margin, right: margin },
      body: report.summary.map(([label, value]) => [label, text(value)]),
      theme: 'plain',
      styles: { fontSize: 10, cellPadding: 4 },
      columnStyles: { 0: { fontStyle: 'bold', cellWidth: 220 } },
      didDrawPage: drawHeader,
    });
    y = (doc as unknown as { lastAutoTable: { finalY: number } }).lastAutoTable.finalY + 18;
  }
  autoTable(doc, {
    startY: y,
    margin: { top: 80, bottom: 40, left: margin, right: margin },
    head: [report.head],
    body: report.body.length ? report.body.map((row) => row.map(text)) : [[{ content: 'No rows.', colSpan: report.head.length }]],
    styles: { fontSize: 9, cellPadding: 5, overflow: 'linebreak' },
    headStyles: { fillColor: primary, textColor: 255 },
    alternateRowStyles: { fillColor: [248, 250, 252] },
    didDrawPage: drawHeader,
  });

  const pages = doc.getNumberOfPages();
  for (let page = 1; page <= pages; page += 1) {
    doc.setPage(page);
    doc.setFont('helvetica', 'normal');
    doc.setFontSize(9);
    doc.setTextColor(...muted);
    doc.text(`${APP_NAME} · ${report.title}`, margin, pageHeight - 20);
    doc.text(`Page ${page} of ${pages}`, pageWidth - margin, pageHeight - 20, { align: 'right' });
  }
  doc.save(`${report.fileName}.pdf`);
}
