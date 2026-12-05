import type { ReactNode } from 'react';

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
}

export default function DataTable<T>({
  columns,
  rows,
  rowKey,
  loading = false,
  error = null,
  emptyText = 'Nothing to show yet.',
  onRowClick,
  isRowSelected,
}: DataTableProps<T>) {
  let message: ReactNode = null;
  if (loading) message = 'Loading...';
  else if (error) message = <span className="ui-table-error" role="alert">{error}</span>;
  else if (rows.length === 0) message = emptyText;

  return (
    <div className="ui-card ui-table-wrap">
      <table className="ui-table">
        <thead>
          <tr>
            {columns.map((col) => (
              <th key={col.key} style={{ textAlign: col.align ?? 'left', width: col.width }}>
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
                onClick={onRowClick ? () => onRowClick(row) : undefined}
              >
                {columns.map((col) => (
                  <td key={col.key} style={{ textAlign: col.align ?? 'left' }}>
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
