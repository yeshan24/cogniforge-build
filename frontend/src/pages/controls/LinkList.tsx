import type { ReactNode } from 'react';
import StatusBadge from '../../components/StatusBadge';
import { LinkIcon } from '../../components/Icons';
import { linkStatus } from '../../api/controls';

export interface LinkItem {
  key: string;
  label: ReactNode;
  status?: string | null;
}

// A titled list of linked items with an optional status badge, as in the library side panel.
export default function LinkList({ title, items, empty }: { title: string; items: LinkItem[]; empty: string }) {
  return (
    <section className="ctl-links">
      <h3 className="ctl-links-title">{title}</h3>
      {items.length === 0 ? (
        <p className="ctl-links-empty">{empty}</p>
      ) : (
        <ul>
          {items.map((item) => {
            const badge = linkStatus(item.status ?? null);
            return (
              <li key={item.key} className="ctl-link-row">
                <LinkIcon size={15} />
                <span className="ctl-link-label">{item.label}</span>
                {badge && <StatusBadge tone={badge[1]}>{badge[0]}</StatusBadge>}
              </li>
            );
          })}
        </ul>
      )}
    </section>
  );
}
