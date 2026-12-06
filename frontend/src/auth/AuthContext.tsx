import { createContext, useCallback, useContext, useEffect, useMemo, useState } from 'react';
import type { ReactNode } from 'react';
import { apiFetch, endSession, refreshSession, setAccessToken, setOnUnauthorized } from '../api/client';
import type { LoginResponse, Role } from '../api/client';
import { useVisiblePolling } from '../components/useVisiblePolling';

/** How often an open, visible tab checks that its session was not revoked elsewhere. */
const SESSION_CHECK_MS = 60_000;

interface AuthContextValue {
  role: Role | null;
  /** The signed-in user's full name, shown in the shell and in exported reports. */
  fullName: string | null;
  isAuthenticated: boolean;
  /** True after the server ended the session (revoked, expired), until the next sign-in. */
  signedOutByServer: boolean;
  login: (email: string, password: string) => Promise<void>;
  logout: () => void;
  /** Updates the name shown in the shell after the user renames themselves. */
  updateFullName: (name: string) => void;
}

const AuthContext = createContext<AuthContextValue | undefined>(undefined);

export function AuthProvider({ children }: { children: ReactNode }) {
  const [role, setRole] = useState<Role | null>(null);
  const [fullName, setFullName] = useState<string | null>(null);
  // True until the first refresh attempt on page load has finished.
  const [restoring, setRestoring] = useState(true);
  const [signedOutByServer, setSignedOutByServer] = useState(false);

  const clearLocal = useCallback(() => {
    setAccessToken(null);
    setRole(null);
    setFullName(null);
  }, []);

  const logout = useCallback(() => {
    setSignedOutByServer(false);
    clearLocal();
    void endSession();
  }, [clearLocal]);

  const login = useCallback(async (email: string, password: string) => {
    const result = await apiFetch<LoginResponse>('/api/auth/login', {
      method: 'POST',
      body: { email, password },
    });
    setAccessToken(result.accessToken);
    setSignedOutByServer(false);
    setRole(result.role);
    setFullName(result.fullName);
  }, []);

  // On page load, restore the session from the refresh cookie. Without one, the login page shows.
  useEffect(() => {
    let active = true;
    refreshSession().then((session) => {
      if (!active) return;
      if (session) {
        setRole(session.role);
        setFullName(session.fullName);
      }
      setRestoring(false);
    });
    return () => {
      active = false;
    };
  }, []);

  // If the session can no longer be refreshed, sign the user out locally and say why.
  useEffect(() => {
    setOnUnauthorized(() => {
      clearLocal();
      setSignedOutByServer(true);
    });
    return () => setOnUnauthorized(null);
  }, [clearLocal]);

  // A session revoked elsewhere (sign out everywhere, password change, an administrator) is noticed
  // when the tab comes back and every minute while it is visible. A 401 here ends the session
  // through the handler above; network errors are ignored.
  const checkSession = useCallback(() => {
    apiFetch('/api/auth/me').catch(() => undefined);
  }, []);
  useVisiblePolling(checkSession, SESSION_CHECK_MS, role !== null);

  const value = useMemo<AuthContextValue>(
    () => ({
      role,
      fullName,
      isAuthenticated: role !== null,
      signedOutByServer,
      login,
      logout,
      updateFullName: setFullName,
    }),
    [role, fullName, signedOutByServer, login, logout],
  );

  return (
    <AuthContext.Provider value={value}>
      {restoring ? (
        <div className="session-restoring" role="status" aria-live="polite">
          Loading your session...
        </div>
      ) : (
        children
      )}
    </AuthContext.Provider>
  );
}

// eslint-disable-next-line react-refresh/only-export-components
export function useAuth(): AuthContextValue {
  const context = useContext(AuthContext);
  if (!context) {
    throw new Error('useAuth must be used inside an AuthProvider');
  }
  return context;
}
