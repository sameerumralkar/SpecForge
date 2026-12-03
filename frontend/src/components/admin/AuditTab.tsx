import { useState } from 'react'
import { Box, Table, TableBody, TableCell, TableHead, TableRow, TextField, Typography } from '@mui/material'
import { useQuery } from '@tanstack/react-query'
import { api } from '../../api/client'

/** The audit log: sign-ins (and failed ones), approvals and administration, newest first. */
export function AuditTab() {
  const events = useQuery({ queryKey: ['admin', 'audit'], queryFn: () => api.audit(1000), staleTime: 0 })
  const [filter, setFilter] = useState('')
  const f = filter.trim().toLowerCase()
  const shown = (events.data ?? []).filter((e) => !f || [e.username, e.action, e.target, e.details].some((x) => x?.toLowerCase().includes(f)))
  return (
    <Box>
      <TextField size="small" label="Filter" placeholder="a user, an action such as SIGN_IN_FAILED, a project…" value={filter}
        onChange={(e) => setFilter(e.target.value)} sx={{ mb: 2, width: 420 }} />
      <Typography variant="caption" color="text.secondary" component="div" sx={{ mb: 1 }}>The latest {events.data?.length ?? 0} events.</Typography>
      <Table size="small" aria-label="Audit log">
        <TableHead>
          <TableRow>
            <TableCell sx={{ width: 190 }}>When</TableCell>
            <TableCell sx={{ width: 140 }}>Who</TableCell>
            <TableCell sx={{ width: 190 }}>What</TableCell>
            <TableCell>On</TableCell>
            <TableCell>Details</TableCell>
          </TableRow>
        </TableHead>
        <TableBody>
          {shown.map((e) => (
            <TableRow key={e.id} hover>
              <TableCell>{new Date(e.at).toLocaleString()}</TableCell>
              <TableCell>{e.username}</TableCell>
              <TableCell sx={{ fontFamily: 'monospace', fontSize: 12 }}>{e.action}</TableCell>
              <TableCell>{e.target}</TableCell>
              <TableCell sx={{ color: 'text.secondary' }}>{e.details}</TableCell>
            </TableRow>
          ))}
        </TableBody>
      </Table>
    </Box>
  )
}
