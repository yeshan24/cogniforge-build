import { BrowserRouter, Navigate, Route, Routes } from 'react-router-dom';
import type { ReactElement } from 'react';
import { AuthProvider } from './auth/AuthContext';
import { ACTION_WRITERS, CONTROL_WRITERS, EVIDENCE_WRITERS, POLICY_WRITERS } from './auth/roles';
import RequireAuth from './auth/RequireAuth';
import Layout from './components/Layout';
import { NAV_ITEMS } from './components/navigation';
import ActivatePage from './pages/ActivatePage';
import ComingSoonPage from './pages/ComingSoonPage';
import DashboardPage from './pages/DashboardPage';
import FrameworksPage from './pages/FrameworksPage';
import LoginPage from './pages/LoginPage';
import AssessmentChecklistPage from './pages/compliance/AssessmentChecklistPage';
import CompliancePage from './pages/compliance/CompliancePage';
import GapsRegisterPage from './pages/compliance/GapsRegisterPage';
import RequirementDetailPage from './pages/compliance/RequirementDetailPage';
import ActionDetailPage from './pages/actions/ActionDetailPage';
import ActionFormPage from './pages/actions/ActionFormPage';
import ActionsPage from './pages/actions/ActionsPage';
import ControlDetailPage from './pages/controls/ControlDetailPage';
import ControlFormPage from './pages/controls/ControlFormPage';
import ControlLibraryPage from './pages/controls/ControlLibraryPage';
import MappingMatrixPage from './pages/controls/MappingMatrixPage';
import EvidenceDetailPage from './pages/evidence/EvidenceDetailPage';
import EvidenceFormPage from './pages/evidence/EvidenceFormPage';
import EvidencePage from './pages/evidence/EvidencePage';
import ApprovalQueuePage from './pages/policies/ApprovalQueuePage';
import PoliciesPage from './pages/policies/PoliciesPage';
import PolicyDetailPage from './pages/policies/PolicyDetailPage';
import PolicyFormPage from './pages/policies/PolicyFormPage';
import ProfilePage from './pages/profile/ProfilePage';
import ReportsPage from './pages/reports/ReportsPage';
import ActivityLogPage from './pages/users/ActivityLogPage';
import UsersPage from './pages/users/UsersPage';

// Built screens. Every other sidebar item shows ComingSoonPage until it is built.
const PAGES: Record<string, ReactElement> = {
  '/dashboard': <DashboardPage />,
  '/compliance': <CompliancePage />,
  '/controls': <ControlLibraryPage />,
  '/policies': <PoliciesPage />,
  '/evidence': <EvidencePage />,
  '/actions': <ActionsPage />,
  // Open to every role, like /api/reports/** on the server.
  '/reports': <ReportsPage />,
  // Guarded by USER_ADMINS (navigation.tsx), the same rule as /api/admin/** on the server.
  '/users': <UsersPage />,
  // Guarded by AUDIT_READERS (navigation.tsx), the same rule as GET /api/audit on the server.
  '/activity-log': <ActivityLogPage />,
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
              <Route path="/profile" element={<ProfilePage />} />
              {/* Reads are open to every role; result recording is checked again by the server. */}
              <Route path="/compliance/gaps" element={<GapsRegisterPage />} />
              <Route path="/compliance/assessments/:id" element={<AssessmentChecklistPage />} />
              <Route path="/compliance/requirements/:id" element={<RequirementDetailPage />} />
              <Route path="/controls/mapping" element={<MappingMatrixPage />} />
              <Route path="/controls/:id" element={<ControlDetailPage />} />
              {/* The server also refuses these writes for other roles (@PreAuthorize). */}
              <Route element={<RequireAuth allowedRoles={CONTROL_WRITERS} />}>
                <Route path="/controls/new" element={<ControlFormPage />} />
                <Route path="/controls/:id/edit" element={<ControlFormPage />} />
              </Route>
              <Route path="/policies/approvals" element={<ApprovalQueuePage />} />
              <Route path="/policies/:id" element={<PolicyDetailPage />} />
              <Route element={<RequireAuth allowedRoles={POLICY_WRITERS} />}>
                <Route path="/policies/new" element={<PolicyFormPage />} />
                <Route path="/policies/:id/versions/new" element={<PolicyFormPage />} />
              </Route>
              <Route path="/evidence/:id" element={<EvidenceDetailPage />} />
              <Route element={<RequireAuth allowedRoles={EVIDENCE_WRITERS} />}>
                <Route path="/evidence/new" element={<EvidenceFormPage />} />
              </Route>
              <Route path="/actions/:id" element={<ActionDetailPage />} />
              <Route element={<RequireAuth allowedRoles={ACTION_WRITERS} />}>
                <Route path="/actions/new" element={<ActionFormPage />} />
              </Route>
            </Route>
          </Route>
          <Route path="*" element={<Navigate to="/login" replace />} />
        </Routes>
      </AuthProvider>
    </BrowserRouter>
  );
}
