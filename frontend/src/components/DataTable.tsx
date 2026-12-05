import type { KeyboardEvent, ReactNode } from 'react';

export interface Column<T> {
  key: string;
  header: string;
  render: (row: T) => ReactNode;
  align?: 'left' | 'right';
  /** Optional fixed column width, e.g. '90px' or '15%'. */
  width?: string;
}

interface DataTableProps<T> {
  columns: Column<T>[];
  rows: T[];
  rowKey: (row: T) => string;
  loading?: boolean;
  error?: string | null;
  emptyText?: string;
  onRowClick?: (row: T) => void;
  /** Highlights a row, e.g. the one shown in a side panel. */
  isRowSelected?: (row: T) => boolean;
  /** Accessible name for the table, e.g. "Controls". */
  label?: string;
}

/**
 * The shared table. On phones it turns into stacked cards (see .ui-table-stack in index.css);
 * clickable rows can be reached with Tab and opened with Enter or Space.
 */
export default function DataTable<T>({
  columns,
  rows,
  rowKey,
  loading = false,
  error = null,
  emptyText = 'Nothing to show yet.',
  onRowClick,
  isRowSelected,
  label,
}: DataTableProps<T>) {
  let message: ReactNode = null;
  if (loading) message = <span role="status">Loading...</span>;
  else if (error) message = <span className="ui-table-error" role="alert">{error}</span>;
  else if (rows.length === 0) message = emptyText;

  function onRowKey(event: KeyboardEvent<HTMLTableRowElement>, row: T) {
    if (event.target !== event.currentTarget) return; // a button or link inside the row
    if (event.key === 'Enter' || event.key === ' ') {
      event.preventDefault();
      onRowClick?.(row);
    }
  }

  return (
    <div className="ui-card ui-table-wrap">
      <table className="ui-table ui-table-stack" aria-label={label} aria-busy={loading || undefined}>
        <thead>
          <tr>
            {columns.map((col) => (
              <th key={col.key} scope="col" style={{ textAlign: col.align ?? 'left', width: col.width }}>
                {col.header}
              </th>
            ))}
          </tr>
        </thead>
        <tbody>
          {message ? (
            <tr>
              <td colSpan={columns.length} className="ui-table-message">
                {message}
              </td>
            </tr>
          ) : (
            rows.map((row) => (
              <tr
                key={rowKey(row)}
                className={
                  [onRowClick && 'ui-table-row-click', isRowSelected?.(row) && 'ui-table-row-selected']
                    .filter(Boolean)
                    .join(' ') || undefined
                }
                aria-selected={isRowSelected ? isRowSelected(row) : undefined}
                tabIndex={onRowClick ? 0 : undefined}
                onClick={onRowClick ? () => onRowClick(row) : undefined}
                onKeyDown={onRowClick ? (event) => onRowKey(event, row) : undefined}
              >
                {columns.map((col) => (
                  <td key={col.key} data-label={col.header} style={{ textAlign: col.align ?? 'left' }}>
                    {col.render(row)}
                  </td>
                ))}
              </tr>
            ))
          )}
        </tbody>
      </table>
    </div>
  );
}
