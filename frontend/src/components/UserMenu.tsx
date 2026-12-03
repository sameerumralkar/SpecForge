import { useState } from 'react'
import { useNavigate } from 'react-router'
import { Badge, Button, Dialog, DialogContent, DialogTitle, Divider, IconButton, ListItemIcon, ListItemText, Menu, MenuItem, Tooltip } from '@mui/material'
import AccountCircleOutlinedIcon from '@mui/icons-material/AccountCircleOutlined'
import AdminPanelSettingsOutlinedIcon from '@mui/icons-material/AdminPanelSettingsOutlined'
import KeyOutlinedIcon from '@mui/icons-material/KeyOutlined'
import LogoutIcon from '@mui/icons-material/Logout'
import FactCheckOutlinedIcon from '@mui/icons-material/FactCheckOutlined'
import { useQueryClient } from '@tanstack/react-query'
import { api } from '../api/client'
import { useChanges } from '../api/hooks'
import { useAccess } from '../lib/access'
import { ChangePasswordForm } from './auth/ChangePasswordForm'

/** Changes waiting (four-eyes approval): the ones you can decide, plus your own sent back. */
export function ChangesButton() {
  const access = useAccess()
  const navigate = useNavigate()
  const changes = useChanges('open', access.approval)
  if (!access.approval) return null
  const waiting = (changes.data ?? []).filter((c) => c.canApprove || (c.mine && c.status === 'REJECTED')).length
  return (
    <Tooltip title="Changes being made and waiting for approval">
      <Button color="inherit" onClick={() => navigate('/changes')} sx={{ textTransform: 'none' }}
        startIcon={<Badge badgeContent={waiting} color="secondary"><FactCheckOutlinedIcon /></Badge>}>
        Changes
      </Button>
    </Tooltip>
  )
}

/** Who is signed in, their roles, and: administration, change password, sign out. */
export function UserMenu() {
  const access = useAccess()
  const navigate = useNavigate()
  const client = useQueryClient()
  const [anchor, setAnchor] = useState<HTMLElement | null>(null)
  const [password, setPassword] = useState(false)
  const admin = access.canAny('USER_ADMIN', 'ROLE_ADMIN', 'REFERENCE_DATA_ADMIN', 'APPLICATION_ADMIN', 'AUDIT_VIEW')
  const user = access.user

  if (!access.me.authEnabled) {
    return admin ? (
      <Tooltip title="Administration: channel, segment and entity values">
        <IconButton color="inherit" aria-label="Administration" onClick={() => navigate('/admin')}><AdminPanelSettingsOutlinedIcon /></IconButton>
      </Tooltip>
    ) : null
  }
  const signOut = async () => {
    setAnchor(null)
    await api.signOut().catch(() => undefined)
    client.removeQueries({ predicate: (q) => q.queryKey[0] !== 'me' })
    await client.invalidateQueries({ queryKey: ['me'] })
  }
  return (
    <>
      <Tooltip title={user ? `${user.displayName ?? user.username} (${user.roles.join(', ') || 'no role'})` : ''}>
        <Button color="inherit" startIcon={<AccountCircleOutlinedIcon />} onClick={(e) => setAnchor(e.currentTarget)} sx={{ textTransform: 'none' }} aria-label="Account">
          {user?.displayName ?? user?.username}
        </Button>
      </Tooltip>
      <Menu anchorEl={anchor} open={!!anchor} onClose={() => setAnchor(null)}>
        <MenuItem disabled>
          <ListItemText primary={user?.username} secondary={user?.roles.length ? user.roles.join(', ') : 'No role yet: ask an admin'} />
        </MenuItem>
        <Divider />
        {admin && <MenuItem onClick={() => { setAnchor(null); navigate('/admin') }}>
          <ListItemIcon><AdminPanelSettingsOutlinedIcon fontSize="small" /></ListItemIcon>Administration
        </MenuItem>}
        {user?.source === 'BUILTIN' && <MenuItem onClick={() => { setAnchor(null); setPassword(true) }}>
          <ListItemIcon><KeyOutlinedIcon fontSize="small" /></ListItemIcon>Change password
        </MenuItem>}
        <MenuItem onClick={signOut}><ListItemIcon><LogoutIcon fontSize="small" /></ListItemIcon>Sign out</MenuItem>
      </Menu>
      <Dialog open={password} onClose={() => setPassword(false)} fullWidth maxWidth="xs">
        <DialogTitle>Change your password</DialogTitle>
        <DialogContent sx={{ pt: '8px !important' }}>
          <ChangePasswordForm onDone={() => setPassword(false)} onCancel={() => setPassword(false)} />
        </DialogContent>
      </Dialog>
    </>
  )
}
