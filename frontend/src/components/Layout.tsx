import { useState } from 'react';
import { Link, Outlet, useLocation, useNavigate } from 'react-router-dom';
import { useAuth } from '../auth/AuthContext';
import { BellIcon, SearchIcon, ShieldIcon } from './Icons';
import { NAV_SECTIONS, canSee, crumbsFor, isActive } from './navigation';

function formatRole(role: string): string {
  return role
    .split('_')
    .map((word) => word.charAt(0) + word.slice(1).toLowerCase())
    .join(' ');
}

function initials(role: string): string {
  return role
    .split('_')
    .map((word) => word.charAt(0))
    .join('')
    .slice(0, 2);
}

export default function Layout() {
  const { role, logout } = useAuth();
  const navigate = useNavigate();
  const location = useLocation();
  const [search, setSearch] = useState('');
  const [menuOpen, setMenuOpen] = useState(false);
  const crumbs = crumbsFor(location.pathname);

  function handleSignOut() {
    logout();
    navigate('/login', { replace: true });
  }

  return (
    <div className="shell">
      <aside className="shell-sidebar">
        <div className="shell-logo">
          <span className="shell-logo-mark">
            <ShieldIcon size={19} />
          </span>
          <span>
            <span className="shell-logo-name">CogniForge</span>
            <span className="shell-logo-sub">Assurance Platform</span>
          </span>
        </div>

        <nav className="shell-nav" aria-label="Main">
          {NAV_SECTIONS.map((section) => {
            const items = section.items.filter((item) => canSee(item, role));
            if (items.length === 0) return null;
            return (
              <div key={section.title}>
                <p className="shell-section">{section.title}</p>
                {items.map((item) => {
                  const active = isActive(item, location.pathname);
                  return (
                    <Link
                      key={item.path}
                      to={item.path}
                      className={active ? 'shell-link active' : 'shell-link'}
                      aria-current={active ? 'page' : undefined}
                    >
                      {item.icon}
                      {item.label}
                    </Link>
                  );
                })}
              </div>
            );
          })}
        </nav>

        <div className="shell-grow" />

        {role && (
          <div className="shell-user">
            <span className="shell-avatar">{initials(role)}</span>
            <span className="shell-user-text">
              <span className="shell-user-role">{formatRole(role)}</span>
              <span className="shell-user-sub">Signed in</span>
            </span>
          </div>
        )}
      </aside>

      <div className="shell-main">
        <header className="shell-topbar">
          <nav className="shell-crumbs" aria-label="Breadcrumb">
            <span>CogniForge</span>
            {crumbs.map((crumb, index) => (
              <span key={crumb} className={index === crumbs.length - 1 ? 'shell-crumb-current' : ''}>
                <span className="shell-crumb-sep">/</span>
                {crumb}
              </span>
            ))}
          </nav>
          <span className="shell-grow" />

          <label className="shell-search">
            <SearchIcon size={16} />
            <input
              type="search"
              placeholder="Search controls, evidence, policies..."
              aria-label="Search"
              value={search}
              onChange={(event) => setSearch(event.target.value)}
            />
          </label>

          <span className="shell-framework-badge">
            <span className="shell-dot" />
            ISO/IEC 27001:2022
          </span>

          <button type="button" className="shell-icon-btn" aria-label="Notifications">
            <BellIcon size={18} />
          </button>

          {role && (
            <div className="shell-menu">
              <button
                type="button"
                className="shell-avatar shell-avatar-btn"
                aria-label={`Account: ${formatRole(role)}`}
                aria-expanded={menuOpen}
                onClick={() => setMenuOpen((open) => !open)}
              >
                {initials(role)}
              </button>
              {menuOpen && (
                <div className="shell-menu-pop" role="menu">
                  <p className="shell-menu-role">{formatRole(role)}</p>
                  <button type="button" role="menuitem" className="shell-menu-item" onClick={handleSignOut}>
                    Sign out
                  </button>
                </div>
              )}
            </div>
          )}
        </header>
        <main className="shell-content">
          <Outlet />
        </main>
      </div>
    </div>
  );
}
