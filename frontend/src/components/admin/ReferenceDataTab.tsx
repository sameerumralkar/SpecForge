import { useState } from 'react'
import {
  Box, Button, Card, CardContent, Chip, IconButton, MenuItem, Stack, Switch, Table, TableBody, TableCell, TableHead, TableRow, TextField, Tooltip, Typography,
} from '@mui/material'
import ArrowUpwardIcon from '@mui/icons-material/ArrowUpward'
import ArrowDownwardIcon from '@mui/icons-material/ArrowDownward'
import DeleteOutlineIcon from '@mui/icons-material/DeleteOutlined'
import CheckIcon from '@mui/icons-material/Check'
import { useQueryClient } from '@tanstack/react-query'
import { api } from '../../api/client'
import { useReferenceData } from '../../api/hooks'
import type { ReferenceKind, ReferenceValue } from '../../api/types'
import { ErrorSummary } from '../ErrorSummary'

const KINDS: { kind: ReferenceKind; key: 'channels' | 'segments' | 'entities'; title: string; hint: string }[] = [
  { kind: 'CHANNEL', key: 'channels', title: 'Channel', hint: 'Where customers use the capability, e.g. PIB or TMRW.' },
  { kind: 'SEGMENT', key: 'segments', title: 'Segment', hint: 'Customer segments, e.g. P – PFS Mass.' },
  { kind: 'ENTITY', key: 'entities', title: 'Entity', hint: 'Legal entities, e.g. SG – Singapore.' },
]

/**
 * The values capabilities are classified by. Renaming a code renames it on every capability; a value in use can't be
 * deleted, but can be retired: it stays where it is and can't be picked any more.
 */
export function ReferenceDataTab() {
  const data = useReferenceData()
  return (
    <Stack spacing={3}>
      <Typography color="text.secondary">
        Every capability (L1 to L8) can have several channels, segments and entities, picked from these lists.
      </Typography>
      {KINDS.map((k) => <ValueList key={k.kind} kind={k.kind} title={k.title} hint={k.hint} values={data.data?.[k.key] ?? []} />)}
    </Stack>
  )
}

/** One admin-maintained list: add, rename (renamed wherever used), reorder, retire, delete when unused. */
export function ValueList({ kind, title, hint, values, usedBy = 'capabilit', applications, prefixes }: {
  kind: ReferenceKind
  title: string
  hint: string
  values: ReferenceValue[]
  /** What holds the values: "capabilit" (capability/capabilities) or "endpoint". */
  usedBy?: 'capabilit' | 'endpoint'
  /** For repositories: the applications one can belong to (adds an Application column). */
  applications?: ReferenceValue[]
  /** Applications and repositories: an error code prefix column (Application code + Repository + Error code). */
  prefixes?: boolean
}) {
  const [newPrefix, setNewPrefix] = useState('')
  const [prefixEdits, setPrefixEdits] = useState<Record<string, string>>({})
  const [newApplication, setNewApplication] = useState('')
  const noun = (n: number) => (usedBy === 'endpoint' ? `endpoint${n === 1 ? '' : 's'}` : `capabilit${n === 1 ? 'y' : 'ies'}`)
  const client = useQueryClient()
  const [error, setError] = useState<unknown>(null)
  const [code, setCode] = useState('')
  const [label, setLabel] = useState('')
  const [edits, setEdits] = useState<Record<string, { code: string; label: string }>>({})

  const act = async (call: () => Promise<unknown>) => {
    try {
      await call()
      setError(null)
      await client.invalidateQueries({ queryKey: ['reference-data'] })
      await client.invalidateQueries({ queryKey: ['projects'] })
    } catch (e) {
      setError(e)
    }
  }
  const save = (v: ReferenceValue, change: Partial<{ code: string; label: string; active: boolean; position: number; application: string; errorPrefix: string }>) =>
    act(() => api.updateReferenceValue(kind, v.id, { code: v.code, label: v.label, active: v.active, ...change }))

  return (
    <Card variant="outlined">
      <CardContent>
        <Typography variant="subtitle1" sx={{ fontWeight: 600 }}>{title}</Typography>
        <Typography variant="body2" color="text.secondary" sx={{ mb: 1 }}>{hint}</Typography>
        <ErrorSummary error={error} />
        <Table size="small" aria-label={`${title} values`}>
          <TableHead>
            <TableRow>
              <TableCell sx={{ width: 160 }}>Code</TableCell>
              <TableCell>Description</TableCell>
              {applications && <TableCell sx={{ width: 200 }}>Application</TableCell>}
              {prefixes && (
                <TableCell sx={{ width: 130 }}>
                  <Tooltip title="Put in front of the error codes of the APIs that belong to it: Application code + Repository + Error code, e.g. PAY-SGQR-E1001">
                    <span>Error code prefix</span>
                  </Tooltip>
                </TableCell>
              )}
              <TableCell sx={{ width: 110 }}>Can be picked</TableCell>
              <TableCell sx={{ width: 120 }}>Used by</TableCell>
              <TableCell sx={{ width: 150 }} />
            </TableRow>
          </TableHead>
          <TableBody>
            {values.map((v, i) => {
              const edit = edits[v.id] ?? { code: v.code, label: v.label ?? '' }
              const dirty = edit.code !== v.code || edit.label !== (v.label ?? '')
              return (
                <TableRow key={v.id} hover sx={{ opacity: v.active ? 1 : 0.6 }}>
                  <TableCell>
                    <TextField size="small" value={edit.code} onChange={(e) => setEdits({ ...edits, [v.id]: { ...edit, code: e.target.value } })}
                      slotProps={{ htmlInput: { 'aria-label': `${title} code ${v.code}` } }} />
                  </TableCell>
                  <TableCell>
                    <TextField size="small" fullWidth value={edit.label} onChange={(e) => setEdits({ ...edits, [v.id]: { ...edit, label: e.target.value } })}
                      slotProps={{ htmlInput: { 'aria-label': `${title} description ${v.code}` } }} />
                  </TableCell>
                  {applications && (
                    <TableCell>
                      <TextField select size="small" fullWidth value={v.application ?? ''} onChange={(e) => save(v, { application: e.target.value })}
                        slotProps={{ htmlInput: { 'aria-label': `${v.code} application` }, select: { displayEmpty: true } }}>
                        <MenuItem value=""><em>none</em></MenuItem>
                        {applications.filter((a) => a.active || a.code === v.application).map((a) => <MenuItem key={a.id} value={a.code}>{a.code}</MenuItem>)}
                      </TextField>
                    </TableCell>
                  )}
                  {prefixes && (
                    <TableCell>
                      <TextField size="small" value={prefixEdits[v.id] ?? v.errorPrefix ?? ''} placeholder="e.g. PAY"
                        onChange={(e) => setPrefixEdits({ ...prefixEdits, [v.id]: e.target.value.toUpperCase() })}
                        onBlur={() => {
                          const wanted = prefixEdits[v.id]
                          if (wanted === undefined || wanted === (v.errorPrefix ?? '')) return
                          save(v, { errorPrefix: wanted }).then(() => setPrefixEdits(({ [v.id]: _, ...rest }) => rest)) // eslint-disable-line @typescript-eslint/no-unused-vars
                        }}
                        slotProps={{ htmlInput: { 'aria-label': `${v.code} error code prefix`, maxLength: 10, style: { fontFamily: 'monospace' } } }} />
                    </TableCell>
                  )}
                  <TableCell>
                    <Tooltip title={v.active ? `Retire it: ${noun(2)} keep it, but it can no longer be picked` : 'Make it available again'}>
                      <Switch checked={v.active} onChange={(e) => save(v, { active: e.target.checked })} slotProps={{ input: { 'aria-label': `${v.code} can be picked` } }} />
                    </Tooltip>
                    {!v.active && <Chip size="small" label="retired" />}
                  </TableCell>
                  <TableCell>{v.usedBy} {noun(v.usedBy)}</TableCell>
                  <TableCell align="right" sx={{ whiteSpace: 'nowrap' }}>
                    {dirty && <Tooltip title={edit.code !== v.code ? `Save: renames ${v.code} on every ${noun(1)}` : 'Save'}>
                      <IconButton size="small" color="primary" aria-label={`Save ${v.code}`} onClick={() => save(v, { code: edit.code, label: edit.label }).then(() => {
                        const { [v.id]: _, ...rest } = edits // eslint-disable-line @typescript-eslint/no-unused-vars
                        setEdits(rest)
                      })}><CheckIcon fontSize="small" /></IconButton>
                    </Tooltip>}
                    <IconButton size="small" aria-label={`Move ${v.code} up`} disabled={i === 0} onClick={() => save(v, { position: i - 1 })}><ArrowUpwardIcon fontSize="small" /></IconButton>
                    <IconButton size="small" aria-label={`Move ${v.code} down`} disabled={i === values.length - 1} onClick={() => save(v, { position: i + 1 })}><ArrowDownwardIcon fontSize="small" /></IconButton>
                    <Tooltip title={v.usedBy ? 'In use: retire it instead' : 'Delete'}>
                      <span><IconButton size="small" aria-label={`Delete ${v.code}`} disabled={v.usedBy > 0} onClick={() => act(() => api.deleteReferenceValue(kind, v.id))}>
                        <DeleteOutlineIcon fontSize="small" />
                      </IconButton></span>
                    </Tooltip>
                  </TableCell>
                </TableRow>
              )
            })}
          </TableBody>
        </Table>
        <Box component="form" sx={{ display: 'flex', gap: 1, mt: 2 }} onSubmit={(e) => {
          e.preventDefault()
          act(() => api.createReferenceValue(kind, { code: code.trim(), label: label.trim() || null, ...(applications ? { application: newApplication || null } : {}),
            ...(prefixes && newPrefix.trim() ? { errorPrefix: newPrefix.trim() } : {}) }))
            .then(() => { setCode(''); setLabel(''); setNewPrefix('') })
        }}>
          <TextField size="small" label={`New ${title.toLowerCase()} code`} value={code} onChange={(e) => setCode(e.target.value)} sx={{ width: 180 }} />
          <TextField size="small" label="Description" value={label} onChange={(e) => setLabel(e.target.value)} sx={{ flex: 1 }} />
          {applications && (
            <TextField select size="small" label="Of application" value={newApplication} onChange={(e) => setNewApplication(e.target.value)} sx={{ width: 200 }}
              slotProps={{ select: { displayEmpty: true }, inputLabel: { shrink: true } }}>
              <MenuItem value=""><em>none</em></MenuItem>
              {applications.filter((a) => a.active).map((a) => <MenuItem key={a.id} value={a.code}>{a.code}</MenuItem>)}
            </TextField>
          )}
          {prefixes && (
            <TextField size="small" label="Error code prefix" value={newPrefix} onChange={(e) => setNewPrefix(e.target.value.toUpperCase())} sx={{ width: 150 }}
              slotProps={{ htmlInput: { maxLength: 10 } }} />
          )}
          <Button type="submit" variant="outlined" disabled={!code.trim()}>Add</Button>
        </Box>
      </CardContent>
    </Card>
  )
}
