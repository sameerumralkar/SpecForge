import { useState } from 'react'
import {
  Box, Button, Checkbox, Chip, Dialog, DialogActions, DialogContent, DialogTitle, FormControlLabel, FormGroup, FormLabel, IconButton,
  MenuItem, Stack, Switch, Table, TableBody, TableCell, TableHead, TableRow, TextField, Tooltip, Typography,
} from '@mui/material'
import EditOutlinedIcon from '@mui/icons-material/EditOutlined'
import LockOpenOutlinedIcon from '@mui/icons-material/LockOpenOutlined'
import DeleteOutlineIcon from '@mui/icons-material/DeleteOutlined'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { api, ApiError } from '../../api/client'
import type { AppUser, AppUserRequest, Role, UserSource } from '../../api/types'
import { ErrorSummary } from '../ErrorSummary'
import { ConfirmDialog } from '../ConfirmDialog'
import { useAccess } from '../../lib/access'

export const SOURCE_LABEL: Record<UserSource, string> = { BUILTIN: 'SpecForge', BITBUCKET: 'Bitbucket' }

/** Users: who can sign in, how, and with which roles. Bitbucket users also appear here after their first sign-in. */
export function UsersTab() {
  const users = useQuery({ queryKey: ['admin', 'users'], queryFn: api.users })
  const roles = useQuery({ queryKey: ['admin', 'roles'], queryFn: api.roles })
  const client = useQueryClient()
  const access = useAccess()
  const [editing, setEditing] = useState<AppUser | 'new' | null>(null)
  const [deleting, setDeleting] = useState<AppUser | null>(null)
  const [error, setError] = useState<unknown>(null)
  const refresh = () => client.invalidateQueries({ queryKey: ['admin'] })

  const act = async (call: () => Promise<unknown>) => {
    try {
      await call()
      setError(null)
      await refresh()
    } catch (e) {
      setError(e)
    }
  }

  return (
    <Box>
      <Stack direction="row" sx={{ alignItems: 'center', mb: 2 }}>
        <Typography color="text.secondary" sx={{ flex: 1 }}>
          People who sign in with the company directory or Bitbucket are added on their first sign-in, as {access.me.methods.length > 1 ? 'Viewers' : 'the default role'};
          give them their roles here.
        </Typography>
        <Button variant="contained" onClick={() => setEditing('new')}>Add user</Button>
      </Stack>
      <ErrorSummary error={error} />
      <Table size="small" aria-label="Users">
        <TableHead>
          <TableRow>
            <TableCell>Username</TableCell>
            <TableCell>Name</TableCell>
            <TableCell>Signs in with</TableCell>
            <TableCell>Roles</TableCell>
            <TableCell>Status</TableCell>
            <TableCell>Last sign-in</TableCell>
            <TableCell />
          </TableRow>
        </TableHead>
        <TableBody>
          {users.data?.map((u) => (
            <TableRow key={u.id} hover>
              <TableCell>{u.username}</TableCell>
              <TableCell>{u.displayName}{u.email && <Typography variant="caption" color="text.secondary" component="div">{u.email}</Typography>}</TableCell>
              <TableCell>{SOURCE_LABEL[u.source]}</TableCell>
              <TableCell>{u.roles.length ? u.roles.map((r) => <Chip key={r} label={r} size="small" sx={{ mr: 0.5 }} />) : <Typography variant="caption" color="text.secondary">none</Typography>}</TableCell>
              <TableCell>
                {!u.active ? <Chip size="small" label="Deactivated" /> : u.locked ? <Chip size="small" color="error" label="Locked" />
                  : u.source === 'BUILTIN' && u.hasPassword === false
                    ? <Tooltip title="Set a password for them (edit the user); they choose their own at first sign-in"><Chip size="small" color="warning" variant="outlined" label="No password yet" /></Tooltip>
                  : u.mustChangePassword ? <Chip size="small" variant="outlined" label="Must change password" /> : <Chip size="small" color="success" variant="outlined" label="Active" />}
              </TableCell>
              <TableCell>{u.lastLoginAt ? new Date(u.lastLoginAt).toLocaleString() : 'never'}</TableCell>
              <TableCell align="right" sx={{ whiteSpace: 'nowrap' }}>
                {u.locked && <Tooltip title="Unlock"><IconButton size="small" aria-label={`Unlock ${u.username}`} onClick={() => act(() => api.unlockUser(u.id))}><LockOpenOutlinedIcon fontSize="small" /></IconButton></Tooltip>}
                <Tooltip title="Edit"><IconButton size="small" aria-label={`Edit ${u.username}`} onClick={() => setEditing(u)}><EditOutlinedIcon fontSize="small" /></IconButton></Tooltip>
                <Tooltip title="Delete"><IconButton size="small" aria-label={`Delete ${u.username}`} onClick={() => setDeleting(u)}><DeleteOutlineIcon fontSize="small" /></IconButton></Tooltip>
              </TableCell>
            </TableRow>
          ))}
        </TableBody>
      </Table>
      {editing && <UserDialog user={editing === 'new' ? null : editing} roles={roles.data ?? []} onClose={() => setEditing(null)} onSaved={refresh} />}
      <ConfirmDialog open={!!deleting} title={`Delete ${deleting?.username}?`} onClose={() => setDeleting(null)}
        onConfirm={() => act(() => api.deleteUser(deleting!.id)).then(() => setDeleting(null))}>
        They can no longer sign in{deleting?.source !== 'BUILTIN' ? ' (until they sign in again, when they are added back as a Viewer: deactivate them to keep them out)' : ''}.
        The audit log keeps what they did.
      </ConfirmDialog>
    </Box>
  )
}

function UserDialog({ user, roles, onClose, onSaved }: { user: AppUser | null; roles: Role[]; onClose: () => void; onSaved: () => void }) {
  const [form, setForm] = useState<AppUserRequest>(() => user
    ? { displayName: user.displayName ?? '', email: user.email ?? '', active: user.active, roleIds: user.roleIds }
    : { username: '', displayName: '', email: '', source: 'BUILTIN', active: true, password: '', roleIds: roles.filter((r) => r.name === 'Viewer').map((r) => r.id) })
  const [error, setError] = useState<unknown>(null)
  const source = user?.source ?? form.source ?? 'BUILTIN'
  const fieldError = (f: string) => (error instanceof ApiError ? error.errorFor(f) : undefined)
  const toggleRole = (id: string) => setForm((f) => ({ ...f, roleIds: f.roleIds?.includes(id) ? f.roleIds.filter((r) => r !== id) : [...(f.roleIds ?? []), id] }))

  const save = async () => {
    try {
      const body = { ...form, password: form.password || undefined }
      if (user) await api.updateUser(user.id, body)
      else await api.createUser(body)
      onSaved()
      onClose()
    } catch (e) {
      setError(e)
    }
  }

  return (
    <Dialog open onClose={onClose} fullWidth maxWidth="sm">
      <DialogTitle>{user ? `Edit ${user.username}` : 'Add a user'}</DialogTitle>
      <DialogContent>
        <Stack spacing={2} sx={{ mt: 1 }}>
          <ErrorSummary error={error} />
          {!user && <>
            <TextField label="Username" value={form.username} onChange={(e) => setForm({ ...form, username: e.target.value })} required autoFocus
              error={!!fieldError('username')} helperText={fieldError('username')} />
            <TextField select label="Signs in with" value={form.source} onChange={(e) => setForm({ ...form, source: e.target.value as UserSource, password: '' })}
              helperText={form.source === 'BUILTIN' ? 'A SpecForge account, with a password you set here' : `Their own ${SOURCE_LABEL[form.source as UserSource]} password: add them now to give them roles before their first sign-in`}>
              <MenuItem value="BUILTIN">SpecForge account</MenuItem>
              <MenuItem value="BITBUCKET">Bitbucket</MenuItem>
            </TextField>
          </>}
          <TextField label="Name" value={form.displayName ?? ''} onChange={(e) => setForm({ ...form, displayName: e.target.value })} />
          <TextField label="Email" value={form.email ?? ''} onChange={(e) => setForm({ ...form, email: e.target.value })} />
          {source === 'BUILTIN' && (
            <TextField label={user ? 'New password (leave empty to keep)' : 'Password'} type="password" value={form.password ?? ''} autoComplete="new-password"
              onChange={(e) => setForm({ ...form, password: e.target.value })} required={!user}
              error={!!fieldError('password')} helperText={fieldError('password') ?? 'At least 10 characters, with letters and digits. They choose their own at first sign-in.'} />
          )}
          <Box>
            <FormLabel component="legend">Roles</FormLabel>
            <FormGroup row>
              {roles.map((r) => (
                <FormControlLabel key={r.id} label={r.name} control={<Checkbox checked={!!form.roleIds?.includes(r.id)} onChange={() => toggleRole(r.id)} />} />
              ))}
            </FormGroup>
            {fieldError('roles') && <Typography color="error" variant="caption">{fieldError('roles')}</Typography>}
          </Box>
          {user && <FormControlLabel label="Active (can sign in)" control={<Switch checked={!!form.active} onChange={(e) => setForm({ ...form, active: e.target.checked })} />} />}
        </Stack>
      </DialogContent>
      <DialogActions>
        <Button onClick={onClose}>Cancel</Button>
        <Button variant="contained" onClick={save}>{user ? 'Save' : 'Add user'}</Button>
      </DialogActions>
    </Dialog>
  )
}
