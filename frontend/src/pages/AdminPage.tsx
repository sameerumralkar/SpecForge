import { useNavigate, useParams } from 'react-router'
import { Alert, Box, Tab, Tabs, Typography } from '@mui/material'
import type { Feature } from '../api/types'
import { useAccess } from '../lib/access'
import { UsersTab } from '../components/admin/UsersTab'
import { RolesTab } from '../components/admin/RolesTab'
import { ReferenceDataTab } from '../components/admin/ReferenceDataTab'
import { ApplicationsTab } from '../components/admin/ApplicationsTab'
import { SignInTab } from '../components/admin/SignInTab'
import { AuditTab } from '../components/admin/AuditTab'
import { LogsTab } from '../components/admin/LogsTab'

const TABS: { id: string; label: string; feature: Feature | null; element: React.ReactNode }[] = [
  { id: 'users', label: 'Users', feature: 'USER_ADMIN', element: <UsersTab /> },
  { id: 'roles', label: 'Roles and permissions', feature: 'ROLE_ADMIN', element: <RolesTab /> },
  { id: 'reference-data', label: 'Channel, segment, entity', feature: 'REFERENCE_DATA_ADMIN', element: <ReferenceDataTab /> },
  { id: 'applications', label: 'Applications and repositories', feature: 'APPLICATION_ADMIN', element: <ApplicationsTab /> },
  { id: 'sign-in', label: 'Sign-in', feature: 'USER_ADMIN', element: <SignInTab /> },
  { id: 'audit', label: 'Audit log', feature: 'AUDIT_VIEW', element: <AuditTab /> },
  { id: 'logs', label: 'Logs', feature: 'LOG_VIEW', element: <LogsTab /> },
]

/** Administration: each tab shows only to people whose roles allow it. */
export function AdminPage() {
  const { tab } = useParams()
  const navigate = useNavigate()
  const access = useAccess()
  const allowed = TABS.filter((t) => !t.feature || access.can(t.feature))
  const current = allowed.find((t) => t.id === tab) ?? allowed[0]
  return (
    <Box sx={{ flex: 1, overflow: 'auto' }}>
      <Box sx={{ px: 3, pt: 2, borderBottom: 1, borderColor: 'divider', bgcolor: 'background.paper', position: 'sticky', top: 0, zIndex: 2 }}>
        <Typography variant="h6">Administration</Typography>
        {!access.me.authEnabled && <Typography variant="body2" color="text.secondary">Sign-in is off here: everyone can do everything.</Typography>}
        {current && (
          <Tabs value={current.id} onChange={(_, v) => navigate(`/admin/${v}`)}>
            {allowed.map((t) => <Tab key={t.id} value={t.id} label={t.label} />)}
          </Tabs>
        )}
      </Box>
      <Box sx={{ p: 3 }}>
        {current ? current.element : <Alert severity="info">Your role doesn't include any administration.</Alert>}
      </Box>
    </Box>
  )
}
