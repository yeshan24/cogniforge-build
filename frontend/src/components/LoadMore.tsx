import Button from './Button';

interface LoadMoreProps {
  /** Rows loaded so far. */
  count: number;
  hasMore: boolean;
  loading: boolean;
  onLoadMore: () => void;
}

/** Shown under a paged list: how many rows are loaded and a button for the next page. */
export default function LoadMore({ count, hasMore, loading, onLoadMore }: LoadMoreProps) {
  if (!hasMore) return null;
  return (
    <div className="ui-load-more">
      <span aria-live="polite">{count} loaded</span>
      <Button variant="outline" onClick={onLoadMore} disabled={loading}>
        {loading ? 'Loading...' : 'Load more'}
      </Button>
    </div>
  );
}
