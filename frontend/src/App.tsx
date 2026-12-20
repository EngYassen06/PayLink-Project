import type { ReactNode } from 'react';
import { Navigate, Route, Routes, useLocation } from 'react-router-dom';
import type { UserRole } from '@/types/api';
import { getDefaultRouteForRole, useAuth } from '@/context/AuthContext';
import { AppShell } from '@/components/layout/AppShell';
import { LoginPage } from '@/pages/LoginPage';
import { RegisterPage } from '@/pages/RegisterPage';
import { DashboardPage } from '@/pages/DashboardPage';
import { PayBillsPage } from '@/pages/PayBillsPage';
import { PaymentsHistoryPage } from '@/pages/PaymentsHistoryPage';
import { AgentCashTopUpPage } from '@/pages/AgentCashTopUpPage';
import { SupportPaymentsPage } from '@/pages/SupportPaymentsPage';
import { SupportUsersPage } from '@/pages/SupportUsersPage';
import { AdminBillersPage } from '@/pages/AdminBillersPage';
import { AdminFeesPage } from '@/pages/AdminFeesPage';
import { AdminConfigPage } from '@/pages/AdminConfigPage';
import { ReconciliationPage } from '@/pages/ReconciliationPage';

function GuestOnly({ children }: { children: ReactNode }) {
  const { user } = useAuth();
  if (user) {
    return <Navigate to={getDefaultRouteForRole(user.role)} replace />;
  }
  return <>{children}</>;
}

function RequireAuth({
  allowedRoles,
  children,
}: {
  allowedRoles?: UserRole[];
  children: ReactNode;
}) {
  const { user } = useAuth();
  const location = useLocation();

  if (!user) {
    return <Navigate to="/login" state={{ from: location }} replace />;
  }

  if (allowedRoles && !allowedRoles.includes(user.role)) {
    return <Navigate to={getDefaultRouteForRole(user.role)} replace />;
  }

  return <>{children}</>;
}

function HomeRedirect() {
  const { user } = useAuth();
  if (!user) {
    return <Navigate to="/login" replace />;
  }
  return <Navigate to={getDefaultRouteForRole(user.role)} replace />;
}

export function App() {
  return (
    <Routes>
      {/* Public Auth Routes */}
      <Route
        path="/login"
        element={
          <GuestOnly>
            <LoginPage />
          </GuestOnly>
        }
      />
      <Route
        path="/register"
        element={
          <GuestOnly>
            <RegisterPage />
          </GuestOnly>
        }
      />

      {/* Authenticated Role-Aware Workspace */}
      <Route
        element={
          <RequireAuth>
            <AppShell />
          </RequireAuth>
        }
      >
        {/* Customer & Agent Flows */}
        <Route
          path="/dashboard"
          element={
            <RequireAuth allowedRoles={['CUSTOMER', 'AGENT']}>
              <DashboardPage />
            </RequireAuth>
          }
        />

        <Route
          path="/pay"
          element={
            <RequireAuth allowedRoles={['CUSTOMER', 'AGENT']}>
              <PayBillsPage />
            </RequireAuth>
          }
        />

        <Route
          path="/payments"
          element={
            <RequireAuth allowedRoles={['CUSTOMER', 'AGENT']}>
              <PaymentsHistoryPage />
            </RequireAuth>
          }
        />

        <Route
          path="/agent/top-up"
          element={
            <RequireAuth allowedRoles={['AGENT']}>
              <AgentCashTopUpPage />
            </RequireAuth>
          }
        />

        {/* Support & Admin Shared Flows */}
        <Route
          path="/support/payments"
          element={
            <RequireAuth allowedRoles={['SUPPORT', 'ADMIN']}>
              <SupportPaymentsPage />
            </RequireAuth>
          }
        />

        <Route
          path="/support/users"
          element={
            <RequireAuth allowedRoles={['SUPPORT', 'ADMIN']}>
              <SupportUsersPage />
            </RequireAuth>
          }
        />

        <Route
          path="/reconciliation"
          element={
            <RequireAuth allowedRoles={['SUPPORT', 'ADMIN']}>
              <ReconciliationPage />
            </RequireAuth>
          }
        />

        {/* Admin-Only Flows */}
        <Route
          path="/admin/billers"
          element={
            <RequireAuth allowedRoles={['ADMIN']}>
              <AdminBillersPage />
            </RequireAuth>
          }
        />

        <Route
          path="/admin/fees"
          element={
            <RequireAuth allowedRoles={['ADMIN']}>
              <AdminFeesPage />
            </RequireAuth>
          }
        />

        <Route
          path="/admin/config"
          element={
            <RequireAuth allowedRoles={['ADMIN']}>
              <AdminConfigPage />
            </RequireAuth>
          }
        />
      </Route>

      {/* Default & Catch-All Redirects */}
      <Route path="/" element={<HomeRedirect />} />
      <Route path="*" element={<HomeRedirect />} />
    </Routes>
  );
}

export default App;
