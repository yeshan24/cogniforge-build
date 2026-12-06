import { NavLink } from 'react-router-dom';
import { useAuth } from '../../auth/AuthContext';
import { AUDIT_READERS, USER_ADMINS } from '../../auth/roles';

/** "Users" and "Activity log" tabs of Users & Access; each shows only for roles that may open it. */
export default function UsersTabs() {
  const { role } = useAuth();
  const tabs = [
    { to: '/users', label: 'Users', roles: USER_ADMINS },
    { to: '/activity-log', label: 'Activity log', roles: AUDIT_READERS },
  ].filter((t) => role !== null && t.roles.includes(role));
  if (tabs.length < 2) return null;
  return (
    <nav className="cmp-tabs" aria-label="Users & Access">
      {tabs.map((t) => (
        <NavLink key={t.to} to={t.to} end className={({ isActive }) => (isActive ? 'cmp-tab active' : 'cmp-tab')}>
          {t.label}
        </NavLink>
      ))}
    </nav>
  );
}
