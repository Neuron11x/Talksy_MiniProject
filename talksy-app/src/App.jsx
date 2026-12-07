import { Routes, Route, Navigate } from 'react-router-dom'
import PrivateRoute from './components/PrivateRoute'
import PublicRoute from './components/PublicRoute'
import RoleRoute from './components/RoleRoute'
import LandingPage from './pages/LandingPage'
import LoginPage from './pages/LoginPage'
import RegisterPage from './pages/RegisterPage'
import ChatPage from './pages/ChatPage'
import GroupsPage from './pages/GroupsPage'
import TasksPage from './pages/TasksPage'
import RemindersPage from './pages/RemindersPage'
import NotificationsPage from './pages/NotificationsPage'
import SettingsPage from './pages/SettingsPage'
import DMPage from './pages/DMPage'
import MeetingsPage from './pages/MeetingsPage'
import WorkspaceSelectPage from './pages/WorkspaceSelectPage'
import AccessDeniedPage from './pages/AccessDeniedPage'

export default function App() {
  return (
    <Routes>
      {/* ── Public routes (anonymous only — authenticated users redirect to /chat) ── */}
      <Route element={<PublicRoute />}>
        <Route path="/" element={<LandingPage />} />
        <Route path="/login" element={<LoginPage />} />
        <Route path="/register" element={<RegisterPage />} />
      </Route>

      {/* ── Protected routes — require an authenticated session ───────── */}
      <Route element={<PrivateRoute />}>
        <Route path="/workspaces" element={<WorkspaceSelectPage />} />
        <Route path="/chat" element={<ChatPage />} />
        <Route path="/groups" element={<GroupsPage />} />
        <Route path="/meetings" element={<MeetingsPage />} />
        <Route path="/meetings/:id" element={<MeetingsPage />} />
        <Route path="/dm" element={<DMPage />} />
        <Route path="/direct" element={<Navigate to="/dm" replace />} />
        <Route path="/tasks" element={<TasksPage />} />
        <Route path="/reminders" element={<RemindersPage />} />
        <Route path="/notifications" element={<NotificationsPage />} />
        <Route path="/settings" element={<SettingsPage />} />

        {/* ── Role-restricted routes — require OWNER or ADMIN role ──────── */}
        <Route element={<RoleRoute allowedRoles={['OWNER', 'ADMIN']} />}>
          <Route path="/settings/workspace" element={<SettingsPage defaultTab="Workspace" />} />
          <Route path="/admin" element={<Navigate to="/settings/workspace" replace />} />
          <Route path="/admin/members" element={<SettingsPage defaultTab="Workspace" />} />
          <Route path="/admin/invitations" element={<SettingsPage defaultTab="Workspace" />} />
        </Route>
      </Route>

      {/* ── Access Denied Page (403) ──────────────────────────────────── */}
      <Route path="/access-denied" element={<AccessDeniedPage />} />

      {/* ── Fallback redirect ─────────────────────────────────────────── */}
      <Route path="*" element={<Navigate to="/" replace />} />
    </Routes>
  )
}
