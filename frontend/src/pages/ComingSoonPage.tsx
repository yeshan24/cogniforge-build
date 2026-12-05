import PageHeader from '../components/PageHeader';

// Stand-in for screens that are not built yet, so every sidebar link works.
export default function ComingSoonPage({ title }: { title: string }) {
  return (
    <>
      <PageHeader title={title} subtitle="This screen is coming in a later sprint." />
      <div className="ui-card">
        <p className="muted">Nothing here yet.</p>
      </div>
    </>
  );
}
