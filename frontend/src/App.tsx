import { useEffect, useState, type ReactNode } from 'react';
import { BrowserRouter, Navigate, Route, Routes } from 'react-router-dom';
import { Navbar } from './components/Navbar';
import { ui } from './components/ui';
import { AuthProvider, useAuth } from './context/AuthContext';
import { ThemeProvider } from './context/ThemeContext';
import { AdminPage } from './pages/AdminPage';
import { AuthPage } from './pages/AuthPage';
import { BattleRoomPage } from './pages/BattleRoomPage';
import { DashboardPage } from './pages/DashboardPage';
import { PracticePage } from './pages/PracticePage';
import { SocketTestPage } from './pages/SocketTestPage';

function SessionRestoreFallback({ onCancel }: { onCancel: () => void }) {
  const [slow, setSlow] = useState(false);

  useEffect(() => {
    const timer = window.setTimeout(() => setSlow(true), 2500);
    return () => window.clearTimeout(timer);
  }, []);

  return (
    <main className={ui.pageNarrow}>
      <div className={`${ui.card} grid gap-3`}>
        <div className="font-semibold">Checking your saved session...</div>
        {slow && (
          <>
            <p className="m-0 text-sm text-[#5d5368] dark:text-[#afa4be]">
              Waiting for the backend server to respond (free cloud instances can take ~30–50s to wake from sleep).
            </p>
            <div>
              <button type="button" className={`${ui.btnBase} ${ui.btnSm} ${ui.btnSecondary}`} onClick={onCancel}>
                Go to Sign In Instead
              </button>
            </div>
          </>
        )}
      </div>
    </main>
  );
}

function RequireAuth({ children, adminOnly = false }: { children: ReactNode; adminOnly?: boolean }) {
  const { user, loading, logout } = useAuth();

  if (loading) {
    return <SessionRestoreFallback onCancel={logout} />;
  }
  if (!user) {
    return <Navigate to="/auth" replace />;
  }
  if (adminOnly && user.role !== 'ADMIN') {
    return <Navigate to="/" replace />;
  }
  return <>{children}</>;
}

function AppRoutes() {
  const { user, loading } = useAuth();

  return (
    <div className="flex min-h-screen flex-col">
      <Navbar />
      <Routes>
        <Route path="/auth" element={!loading && user ? <Navigate to="/" replace /> : <AuthPage />} />
        <Route
          path="/"
          element={
            <RequireAuth>
              <DashboardPage />
            </RequireAuth>
          }
        />
        <Route
          path="/practice"
          element={
            <RequireAuth>
              <PracticePage />
            </RequireAuth>
          }
        />
        <Route
          path="/practice/:sessionId"
          element={
            <RequireAuth>
              <PracticePage />
            </RequireAuth>
          }
        />
        <Route
          path="/battle/:roomCode"
          element={
            <RequireAuth>
              <BattleRoomPage />
            </RequireAuth>
          }
        />
        <Route
          path="/socket-test"
          element={
            <RequireAuth>
              <SocketTestPage />
            </RequireAuth>
          }
        />
        <Route
          path="/admin"
          element={
            <RequireAuth adminOnly>
              <AdminPage />
            </RequireAuth>
          }
        />
        <Route path="*" element={<Navigate to="/" replace />} />
      </Routes>
    </div>
  );
}

export default function App() {
  return (
    <ThemeProvider>
      <AuthProvider>
        <BrowserRouter>
          <AppRoutes />
        </BrowserRouter>
      </AuthProvider>
    </ThemeProvider>
  );
}
