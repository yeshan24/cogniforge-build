import { BrowserRouter, Navigate, Route, Routes } from 'react-router-dom';
import type { ReactElement } from 'react';
import { AuthProvider } from './auth/AuthContext';
import RequireAuth from './auth/RequireAuth';
import Layout from './components/Layout';
import { NAV_ITEMS } from './components/navigation';
import ActivatePage from './pages/ActivatePage';
import ComingSoonPage from './pages/ComingSoonPage';
import DashboardPage from './pages/DashboardPage';
import FrameworksPage from './pages/FrameworksPage';
import LoginPage from './pages/LoginPage';

// Built screens. Every other sidebar item shows ComingSoonPage until it is built.
const PAGES: Record<string, ReactElement> = {
  '/dashboard': <DashboardPage />,
  // Compliance currently opens the frameworks list.
  '/compliance': <Navigate to="/frameworks" replace />,
};

export default function App() {
  return (
    <BrowserRouter>
      <AuthProvider>
        <Routes>
          <Route path="/login" element={<LoginPage />} />
          <Route path="/activate" element={<ActivatePage />} />
          <Route element={<RequireAuth />}>
            <Route element={<Layout />}>
              {NAV_ITEMS.map((item) => (
                <Route key={item.path} element={<RequireAuth allowedRoles={item.allowedRoles} />}>
                  <Route
                    path={item.path}
                    element={PAGES[item.path] ?? <ComingSoonPage title={item.label} />}
                  />
                </Route>
              ))}
              <Route path="/frameworks" element={<FrameworksPage />} />
            </Route>
          </Route>
          <Route path="*" element={<Navigate to="/login" replace />} />
        </Routes>
      </AuthProvider>
    </BrowserRouter>
  );
}
