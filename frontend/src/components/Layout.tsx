import { useEffect, useState } from 'react';
import { Link, Outlet, useLocation, useNavigate } from 'react-router-dom';
import { frameworkLabel } from '../api/compliance';
import { chooseFramework, pickFramework, useActiveFrameworks, useChosenFramework } from '../api/frameworkChoice';
import { useAuth } from '../auth/AuthContext';
import { ROLE_LABELS } from '../auth/roles';
import { ChevronDownIcon, CloseIcon, LogOutIcon, MenuIcon, ShieldIcon, UserIcon } from './Icons';
import MenuButton from './MenuButton';
import { initials } from './initials';
import { NAV_SECTIONS, canSee, crumbsFor, isActive } from './navigation';
import { usePageTitle } from './usePageTitle';

export default function Layout() {
  const { role, fullName, logout } = useAuth();
  const navigate = useNavigate();
  const location = useLocation();
  const [navOpen, setNavOpen] = useState(false);
  const crumbs = crumbsFor(location.pathname);
  const { frameworks } = useActiveFrameworks();
  const chosen = useChosenFramework();
  const current = pickFramework(frameworks, chosen);
  const currentFramework = frameworks?.find((f) => f.code === current);
  usePageTitle(crumbs[crumbs.length - 1]);

  // Close the drawer when the page changes.
  const [lastPath, setLastPath] = useState(location.pathname);
  if (lastPath !== location.pathname) {
    setLastPath(location.pathname);
    setNavOpen(false);
  }

  // Escape closes the drawer. The topbar menus handle their own keys.
  useEffect(() => {
    if (!navOpen) return;
    function onKey(event: KeyboardEvent) {
      if (event.key === 'Escape') setNavOpen(false);
    }
    document.addEventListener('keydown', onKey);
    return () => document.removeEventListener('keydown', onKey);
  }, [navOpen]);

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

          {frameworks && frameworks.length > 0 && current && currentFramework && (
            <MenuButton
              label={`Framework: ${frameworkLabel(currentFramework)}. Change framework`}
              menuLabel="Frameworks"
              triggerClassName="shell-framework-badge"
              menuClassName="shell-framework-menu"
              items={frameworks.map((f) => ({
                key: f.code,
                label: frameworkLabel(f),
                detail: f.custom ? 'Custom framework' : undefined,
                checked: f.code === current,
                onSelect: () => chooseFramework(f.code),
              }))}
            >
              <span className="shell-dot" aria-hidden="true" />
              <span className="shell-framework-name">{frameworkLabel(currentFramework)}</span>
              <ChevronDownIcon size={14} />
            </MenuButton>
          )}

          {role && (
            <MenuButton
              label={`Account menu for ${displayName}, ${ROLE_LABELS[role]}`}
              menuLabel="Account"
              triggerClassName="shell-avatar shell-avatar-btn"
              menuClassName="shell-account-menu"
              header={
                <span className="shell-account-head">
                  <span className="shell-avatar" aria-hidden="true">{initials(displayName)}</span>
                  <span className="shell-account-text">
                    <strong>{displayName}</strong>
                    <span>{ROLE_LABELS[role]}</span>
                  </span>
                </span>
              }
              items={[
                {
                  key: 'profile',
                  label: 'Profile & Settings',
                  icon: <UserIcon size={16} />,
                  onSelect: () => navigate('/profile'),
                },
                {
                  key: 'signout',
                  label: 'Sign out',
                  icon: <LogOutIcon size={16} />,
                  danger: true,
                  onSelect: handleSignOut,
                },
              ]}
            >
              {initials(displayName)}
            </MenuButton>
          )}
        </header>
        <main className="shell-content" id="main-content" tabIndex={-1}>
          <Outlet />
        </main>
      </div>
    </div>
  );
}
