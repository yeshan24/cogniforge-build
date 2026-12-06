import { createContext, useCallback, useContext, useEffect, useMemo, useState } from 'react';
import type { ReactNode } from 'react';
import { apiFetch, endSession, refreshSession, setAccessToken, setOnUnauthorized } from '../api/client';
import type { LoginResponse, Role } from '../api/client';

interface AuthContextValue {
  role: Role | null;
  /** The signed-in user's full name, shown in the shell and in exported reports. */
  fullName: string | null;
  isAuthenticated: boolean;
  login: (email: string, password: string) => Promise<void>;
  logout: () => void;
}

const AuthContext = createContext<AuthContextValue | undefined>(undefined);

export function AuthProvider({ children }: { children: ReactNode }) {
  const [role, setRole] = useState<Role | null>(null);
  const [fullName, setFullName] = useState<string | null>(null);
  // True until the first refresh attempt on page load has finished.
  const [restoring, setRestoring] = useState(true);

  const clearLocal = useCallback(() => {
    setAccessToken(null);
    setRole(null);
    setFullName(null);
  }, []);

  const logout = useCallback(() => {
    clearLocal();
    void endSession();
  }, [clearLocal]);

  const login = useCallback(async (email: string, password: string) => {
    const result = await apiFetch<LoginResponse>('/api/auth/login', {
      method: 'POST',
      body: { email, password },
    });
    setAccessToken(result.accessToken);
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

  // If the session can no longer be refreshed, sign the user out locally.
  useEffect(() => {
    setOnUnauthorized(clearLocal);
    return () => setOnUnauthorized(null);
  }, [clearLocal]);

  const value = useMemo<AuthContextValue>(
    () => ({ role, fullName, isAuthenticated: role !== null, login, logout }),
    [role, fullName, login, logout],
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
