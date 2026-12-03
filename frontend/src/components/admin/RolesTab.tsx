import { Fragment, useEffect, useState } from 'react'
import {
  Box, Button, Checkbox, Dialog, DialogActions, DialogContent, DialogTitle, IconButton, MenuItem, Stack, Table, TableBody, TableCell,
  TableHead, TableRow, TextField, Tooltip, Typography,
} from '@mui/material'
import DeleteOutlineIcon from '@mui/icons-material/DeleteOutlined'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { api } from '../../api/client'
import type { Feature, Role } from '../../api/types'
import { ErrorSummary } from '../ErrorSummary'
import { ConfirmDialog } from '../ConfirmDialog'

/**
 * The role matrix: every feature (rows, by group) against every role (columns). Tick what each role may do, then save.
 * Who has which role is set on the Users tab.
 */
export function RolesTab() {
  const features = useQuery({ queryKey: ['admin', 'features'], queryFn: api.features })
  const roles = useQuery({ queryKey: ['admin', 'roles'], queryFn: api.roles })
  const client = useQueryClient()
  const [matrix, setMatrix] = useState<Record<string, Feature[]>>({})
  const [error, setError] = useState<unknown>(null)
  const [adding, setAdding] = useState(false)
  const [deleting, setDeleting] = useState<Role | null>(null)
  useEffect(() => {
    if (roles.data) setMatrix(Object.fromEntries(roles.data.map((r) => [r.id, r.features])))
  }, [roles.data])

  const changed = (roles.data ?? []).filter((r) => {
    const now = matrix[r.id] ?? []
    return now.length !== r.features.length || now.some((f) => !r.features.includes(f))
  })
  const toggle = (roleId: string, f: Feature) => setMatrix((m) => ({
    ...m, [roleId]: m[roleId]?.includes(f) ? m[roleId].filter((x) => x !== f) : [...(m[roleId] ?? []), f],
  }))
  const save = async () => {
    try {
      for (const r of changed) await api.updateRole(r.id, { name: r.name, description: r.description, features: matrix[r.id] })
      setError(null)
      await client.invalidateQueries({ queryKey: ['admin'] })
      await client.invalidateQueries({ queryKey: ['me'] })
    } catch (e) {
      setError(e)
    }
  }
  const groups = [...new Set((features.data ?? []).map((f) => f.group))]

  return (
    <Box>
      <Stack direction="row" spacing={1} sx={{ alignItems: 'center', mb: 2 }}>
        <Typography color="text.secondary" sx={{ flex: 1 }}>
          Tick what each role may do. A person has every feature of all their roles. Changes apply at once, also to people signed in.
        </Typography>
        <Button onClick={() => setAdding(true)}>New role</Button>
        <Button onClick={() => roles.data && setMatrix(Object.fromEntries(roles.data.map((r) => [r.id, r.features])))} disabled={!changed.length}>Discard</Button>
        <Button variant="contained" onClick={save} disabled={!changed.length}>Save{changed.length ? ` (${changed.length})` : ''}</Button>
      </Stack>
      <ErrorSummary error={error} />
      <Table size="small" aria-label="Role matrix" sx={{ '& td, & th': { py: 0.5 } }}>
        <TableHead>
          <TableRow>
            <TableCell>Feature</TableCell>
            {roles.data?.map((r) => (
              <TableCell key={r.id} align="center" sx={{ minWidth: 110 }}>
                <Stack direction="row" spacing={0.5} sx={{ alignItems: 'center', justifyContent: 'center' }}>
                  <Tooltip title={`${r.description ?? ''} (${r.users} user${r.users === 1 ? '' : 's'})`}><span>{r.name}</span></Tooltip>
                  {!r.systemRole && <IconButton size="small" aria-label={`Delete role ${r.name}`} onClick={() => setDeleting(r)}><DeleteOutlineIcon fontSize="inherit" /></IconButton>}
                </Stack>
              </TableCell>
            ))}
          </TableRow>
        </TableHead>
        <TableBody>
          {groups.map((g) => (
            <Fragment key={g}>
              <TableRow><TableCell colSpan={(roles.data?.length ?? 0) + 1} sx={{ bgcolor: 'grey.50', fontWeight: 600 }}>{g}</TableCell></TableRow>
              {features.data?.filter((f) => f.group === g).map((f) => (
                <TableRow key={f.feature} hover>
                  <TableCell>
                    <Tooltip title={f.description} placement="right"><span>{f.label}</span></Tooltip>
                  </TableCell>
                  {roles.data?.map((r) => (
                    <TableCell key={r.id} align="center" padding="checkbox">
                      <Checkbox size="small" checked={!!matrix[r.id]?.includes(f.feature)} onChange={() => toggle(r.id, f.feature)}
                        slotProps={{ input: { 'aria-label': `${r.name}: ${f.label}` } }} />
                    </TableCell>
                  ))}
                </TableRow>
              ))}
            </Fragment>
          ))}
        </TableBody>
      </Table>
      {adding && <NewRoleDialog roles={roles.data ?? []} onClose={() => setAdding(false)} onSaved={() => client.invalidateQueries({ queryKey: ['admin'] })} />}
      <ConfirmDialog open={!!deleting} title={`Delete the role ${deleting?.name}?`} onClose={() => setDeleting(null)}
        onConfirm={async () => {
          try { await api.deleteRole(deleting!.id); setError(null) } catch (e) { setError(e) }
          setDeleting(null)
          await client.invalidateQueries({ queryKey: ['admin'] })
        }}>
        {deleting?.users ? `${deleting.users} user${deleting.users === 1 ? '' : 's'} lose${deleting.users === 1 ? 's' : ''} it.` : 'Nobody has it.'}
      </ConfirmDialog>
    </Box>
  )
}

function NewRoleDialog({ roles, onClose, onSaved }: { roles: Role[]; onClose: () => void; onSaved: () => void }) {
  const [name, setName] = useState('')
  const [description, setDescription] = useState('')
  const [copyFrom, setCopyFrom] = useState('')
  const [error, setError] = useState<unknown>(null)
  const save = async () => {
    try {
      await api.createRole({ name, description, features: roles.find((r) => r.id === copyFrom)?.features ?? [] })
      onSaved()
      onClose()
    } catch (e) {
      setError(e)
    }
  }
  return (
    <Dialog open onClose={onClose} fullWidth maxWidth="xs">
      <DialogTitle>New role</DialogTitle>
      <DialogContent>
        <Stack spacing={2} sx={{ mt: 1 }}>
          <ErrorSummary error={error} />
          <TextField label="Name" value={name} onChange={(e) => setName(e.target.value)} autoFocus required />
          <TextField label="Description" value={description} onChange={(e) => setDescription(e.target.value)} multiline />
          <TextField select label="Start with the features of" value={copyFrom} onChange={(e) => setCopyFrom(e.target.value)}>
            <MenuItem value="">none</MenuItem>
            {roles.map((r) => <MenuItem key={r.id} value={r.id}>{r.name}</MenuItem>)}
          </TextField>
        </Stack>
      </DialogContent>
      <DialogActions>
        <Button onClick={onClose}>Cancel</Button>
        <Button variant="contained" onClick={save} disabled={!name.trim()}>Create</Button>
      </DialogActions>
    </Dialog>
  )
}
