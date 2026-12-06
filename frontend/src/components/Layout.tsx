import { useEffect, useRef, useState } from 'react';
import { Link, Outlet, useLocation, useNavigate } from 'react-router-dom';
import { frameworkLabel } from '../api/compliance';
import { chooseFramework, pickFramework, useActiveFrameworks, useChosenFramework } from '../api/frameworkChoice';
import { useAuth } from '../auth/AuthContext';
import { ROLE_LABELS } from '../auth/roles';
import { CloseIcon, MenuIcon, ShieldIcon } from './Icons';
import { NAV_SECTIONS, canSee, crumbsFor, isActive } from './navigation';
import { usePageTitle } from './usePageTitle';

function initials(text: string): string {
  return text
    .split(/[\s_]+/)
    .filter(Boolean)
    .map((word) => word.charAt(0).toUpperCase())
    .join('')
    .slice(0, 2);
}

export default function Layout() {
  const { role, fullName, logout } = useAuth();
  const navigate = useNavigate();
  const location = useLocation();
  const [menuOpen, setMenuOpen] = useState(false);
  const [navOpen, setNavOpen] = useState(false);
  const menuRef = useRef<HTMLDivElement>(null);
  const crumbs = crumbsFor(location.pathname);
  const { frameworks } = useActiveFrameworks();
  const chosen = useChosenFramework();
  const current = pickFramework(frameworks, chosen);
  usePageTitle(crumbs[crumbs.length - 1]);

  // Close the drawer and the account menu when the page changes.
  const [lastPath, setLastPath] = useState(location.pathname);
  if (lastPath !== location.pathname) {
    setLastPath(location.pathname);
    setNavOpen(false);
    setMenuOpen(false);
  }

  // Escape closes whichever is open; a click outside closes the account menu.
  useEffect(() => {
    if (!menuOpen && !navOpen) return;
    function onKey(event: KeyboardEvent) {
      if (event.key === 'Escape') {
        setMenuOpen(false);
        setNavOpen(false);
      }
    }
    function onPointer(event: PointerEvent) {
      if (menuRef.current && !menuRef.current.contains(event.target as Node)) setMenuOpen(false);
    }
    document.addEventListener('keydown', onKey);
    document.addEventListener('pointerdown', onPointer);
    return () => {
      document.removeEventListener('keydown', onKey);
      document.removeEventListener('pointerdown', onPointer);
    };
  }, [menuOpen, navOpen]);

  function handleSignOut() {
    logout();
    navigate('/login', { replace: true });
  }

  const displayName = fullName ?? (role ? ROLE_LABELS[role] : '');

  return (
    <div className={navOpen ? 'shell shell-nav-open' : 'shell'}>
      <a className="skip-link" href="#main-content">
        Skip to content
      </a>
      <aside className="shell-sidebar" id="shell-sidebar" aria-label="Sidebar">
        <div className="shell-logo">
          <span className="shell-logo-mark">
            <ShieldIcon size={19} />
          </span>
          <span>
            <span className="shell-logo-name">CogniForge</span>
            <span className="shell-logo-sub">Assurance Platform</span>
          </span>
          <button
            type="button"
            className="shell-icon-btn shell-nav-close"
            aria-label="Close menu"
            onClick={() => setNavOpen(false)}
          >
            <CloseIcon size={18} />
          </button>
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
            <span className="shell-avatar" aria-hidden="true">{initials(displayName)}</span>
            <span className="shell-user-text">
              <span className="shell-user-role">{displayName}</span>
              <span className="shell-user-sub">{ROLE_LABELS[role]}</span>
            </span>
          </div>
        )}
      </aside>
      {navOpen && <div className="shell-scrim" aria-hidden="true" onClick={() => setNavOpen(false)} />}

      <div className="shell-main">
        <header className="shell-topbar">
          <button
            type="button"
            className="shell-icon-btn shell-menu-btn"
            aria-label="Open menu"
            aria-controls="shell-sidebar"
            aria-expanded={navOpen}
            onClick={() => setNavOpen(true)}
          >
            <MenuIcon size={20} />
          </button>
          <nav className="shell-crumbs" aria-label="Breadcrumb">
            <span className="shell-crumb-root">CogniForge</span>
            {crumbs.map((crumb, index) => (
              <span
                key={crumb}
                className={index === crumbs.length - 1 ? 'shell-crumb-current' : 'shell-crumb-parent'}
                aria-current={index === crumbs.length - 1 ? 'page' : undefined}
              >
                <span className="shell-crumb-sep" aria-hidden="true">/</span>
                {crumb}
              </span>
            ))}
          </nav>
          <span className="shell-grow" />

          {frameworks && frameworks.length > 0 && current && (
            <label className="shell-framework-badge">
              <span className="shell-dot" aria-hidden="true" />
              <select
                aria-label="Framework"
                value={current}
                onChange={(event) => chooseFramework(event.target.value)}
              >
                {frameworks.map((f) => (
                  <option key={f.code} value={f.code}>
                    {frameworkLabel(f)}
                  </option>
                ))}
              </select>
              <span className="shell-framework-caret" aria-hidden="true" />
            </label>
          )}

          {role && (
            <div className="shell-menu" ref={menuRef}>
              <button
                type="button"
                className="shell-avatar shell-avatar-btn"
                aria-label={`Account: ${displayName}, ${ROLE_LABELS[role]}`}
                aria-haspopup="menu"
                aria-expanded={menuOpen}
                onClick={() => setMenuOpen((open) => !open)}
              >
                {initials(displayName)}
              </button>
              {menuOpen && (
                <div className="shell-menu-pop" role="menu">
                  <p className="shell-menu-role">
                    {fullName && <strong>{fullName}</strong>}
                    {ROLE_LABELS[role]}
                  </p>
                  <button type="button" role="menuitem" className="shell-menu-item" onClick={handleSignOut}>
                    Sign out
                  </button>
                </div>
              )}
            </div>
          )}
        </header>
        <main className="shell-content" id="main-content" tabIndex={-1}>
          <Outlet />
        </main>
      </div>
    </div>
  );
}
