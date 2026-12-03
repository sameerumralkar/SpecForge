import { useState } from 'react'
import { useNavigate, useParams } from 'react-router'
import {
  Alert, Box, Button, Card, CardContent, CircularProgress, Dialog, DialogActions, DialogContent, DialogTitle, IconButton, List,
  ListItemButton, ListItemText, MenuItem, Stack, Table, TableBody, TableCell, TableHead, TableRow, TextField, Tooltip, Typography,
} from '@mui/material'
import AddIcon from '@mui/icons-material/Add'
import ArrowUpwardIcon from '@mui/icons-material/ArrowUpward'
import ArrowDownwardIcon from '@mui/icons-material/ArrowDownward'
import DeleteOutlinedIcon from '@mui/icons-material/DeleteOutlined'
import HubOutlinedIcon from '@mui/icons-material/HubOutlined'
import { useQueryClient } from '@tanstack/react-query'
import { api } from '../api/client'
import { keys, useCapabilities, useEndpoints, useFlows, useProject } from '../api/hooks'
import type { Endpoint, Flow, FlowDetail, FlowRequest } from '../api/types'
import { EditorHeader } from '../components/EditorHeader'
import { ErrorSummary } from '../components/ErrorSummary'
import { ConfirmDialog } from '../components/ConfirmDialog'
import { DiagramPanel } from '../components/DiagramPanel'
import { UnsavedChangesGuard } from '../components/UnsavedChangesGuard'
import { ScreenHelp } from '../components/help/ScreenHelp'
import { errorText } from '../lib/errors'
import { useDraft } from '../lib/useDraft'
import { useAccess, useEditLock } from '../lib/access'
import { StartChangeDialog } from '../components/changes/StartChangeDialog'

const route = (e: Endpoint) => (e.kind === 'REST' ? `${e.httpMethod} ${e.path}` : `${e.operation} ${e.channel}`)
const defaultActor = (e: Endpoint | undefined) => (!e ? '' : e.kind === 'REST' ? 'Client' : e.operation === 'RECEIVE' ? 'Publisher' : 'Subscribers')

const toRequest = (f: Flow): FlowRequest => ({
  name: f.name, description: f.description ?? '', detail: f.detail,
  steps: f.steps.map((s) => ({ endpointId: s.endpointId, actor: s.actor ?? '', note: s.note ?? '' })),
})

/**
 * Flows: journeys across the project's APIs (e.g. issue a QR code, pay it, settle it, tell the merchant). Each flow is
 * one sequence diagram linking the APIs; it is also listed with the project's diagrams and downloads.
 */
export function FlowsPage() {
  const { projectId, flowId } = useParams()
  const flows = useFlows(projectId)
  const navigate = useNavigate()
  const client = useQueryClient()
  const lock = useEditLock()
  const [fromCapability, setFromCapability] = useState(false)
  const [starting, setStarting] = useState(false)
  const project = useProject(projectId!)
  const access = useAccess()
  // A live project under approval: say so, and offer to start a change (flows are made in the working copy).
  const live = !!project.data && !project.data.draft && access.needsApproval
  const ownCopy = live && project.data?.openChange && access.isMe(project.data.openChange.maker) ? project.data.openChange.draftId : null
  const [error, setError] = useState<unknown>(null)
  const chosen = flows.data?.find((f) => f.id === flowId) ?? (flowId ? undefined : flows.data?.[0])
  const base = `/projects/${projectId}/flows`

  const refresh = async () => {
    await client.invalidateQueries({ queryKey: ['projects', projectId, 'flows'] })
    await client.invalidateQueries({ queryKey: keys.diagrams(projectId!) })
    await client.invalidateQueries({ queryKey: keys.project(projectId!) })
  }
  const createEmpty = async () => {
    try {
      const endpoints = await api.endpoints(projectId!)
      if (!endpoints.length) throw new Error('Create an endpoint first: a flow is made of APIs.')
      const names = new Set((flows.data ?? []).map((f) => f.name.toLowerCase()))
      let name = 'New flow'
      for (let n = 2; names.has(name.toLowerCase()); n++) name = `New flow ${n}`
      const f = await api.createFlow(projectId!, { name, steps: [{ endpointId: endpoints[0].id, actor: null }] })
      setError(null)
      await refresh()
      navigate(`${base}/${f.id}`)
    } catch (e) {
      setError(e)
    }
  }

  if (!flows.data) return flows.error ? <Box sx={{ p: 3 }}><ErrorSummary error={flows.error} /></Box> : <CircularProgress sx={{ m: 4 }} />

  return (
    <Box sx={{ display: 'flex', minHeight: '100%' }}>
      <Box component="nav" sx={{ width: 260, flexShrink: 0, borderRight: 1, borderColor: 'divider', bgcolor: 'background.paper' }}>
        <Stack direction="row" sx={{ alignItems: 'center', px: 2, pt: 2 }} spacing={1}>
          <Typography variant="h6" sx={{ flex: 1 }}>Flows</Typography>
          <ScreenHelp screen="flows" />
        </Stack>
        <Typography variant="body2" color="text.secondary" sx={{ px: 2, pb: 1 }}>
          A journey across your APIs, drawn as one sequence diagram.
        </Typography>
        <Stack spacing={1} sx={{ px: 2, pb: 1 }}>
          <Button size="small" variant="outlined" startIcon={<HubOutlinedIcon />} disabled={lock.locked} onClick={() => setFromCapability(true)}>From a capability…</Button>
          <Button size="small" startIcon={<AddIcon />} disabled={lock.locked} onClick={createEmpty}>New empty flow</Button>
          {lock.locked && (
            <Alert severity="info" sx={{ py: 0 }}>
              {live ? 'This project is live: flows are made in a working copy, then approved.' : lock.reason}
              {live && ownCopy && <Button size="small" sx={{ display: 'block', px: 0 }} onClick={() => navigate(`/projects/${ownCopy}/flows`)}>Open my working copy</Button>}
              {live && !ownCopy && !project.data?.openChange && access.can('CHANGE_SUBMIT') &&
                <Button size="small" sx={{ display: 'block', px: 0 }} onClick={() => setStarting(true)}>Start a change</Button>}
            </Alert>
          )}
        </Stack>
        <ErrorSummary error={error} />
        <List dense aria-label="Flows">
          {flows.data.map((f) => (
            <ListItemButton key={f.id} selected={f.id === chosen?.id} onClick={() => navigate(`${base}/${f.id}`)}>
              <ListItemText primary={f.name} secondary={`${f.steps.length} API${f.steps.length === 1 ? '' : 's'}`} />
            </ListItemButton>
          ))}
        </List>
        {flows.data.length === 0 && (
          <Typography variant="body2" color="text.secondary" sx={{ px: 2 }}>
            No flows yet. The quickest start: <strong>From a capability</strong> takes every API linked to it and below it.
          </Typography>
        )}
      </Box>
      <Box sx={{ flex: 1, minWidth: 0 }}>
        {chosen ? <FlowEditor key={chosen.id} projectId={projectId!} flow={chosen} onChanged={refresh} onDeleted={() => navigate(base)} />
          : flowId ? <Alert severity="warning" sx={{ m: 3 }}>This flow no longer exists.</Alert> : null}
      </Box>
      {project.data && <StartChangeDialog project={project.data} open={starting} onClose={() => setStarting(false)} openPath="/flows" />}
      {fromCapability && <FromCapabilityDialog projectId={projectId!} onClose={() => setFromCapability(false)}
        onCreated={async (f) => { await refresh(); navigate(`${base}/${f.id}`) }} />}
    </Box>
  )
}

function FlowEditor({ projectId, flow, onChanged, onDeleted }: { projectId: string; flow: Flow; onChanged: () => Promise<void>; onDeleted: () => void }) {
  const endpoints = useEndpoints(projectId)
  const { draft, setDraft, dirty, saved, reset } = useDraft(toRequest(flow))
  const [error, setError] = useState<unknown>(null)
  const [saving, setSaving] = useState(false)
  const [deleting, setDeleting] = useState(false)
  const all = endpoints.data ?? []
  const byId = new Map(all.map((e) => [e.id, e]))
  const steps = draft.steps
  const setSteps = (s: FlowRequest['steps']) => setDraft({ ...draft, steps: s })
  const move = (i: number, by: number) => {
    const next = [...steps]
    const [s] = next.splice(i, 1)
    next.splice(i + by, 0, s)
    setSteps(next)
  }

  const save = async () => {
    setSaving(true)
    try {
      const updated = await api.updateFlow(projectId, flow.id, draft)
      saved(toRequest(updated))
      setError(null)
      await onChanged()
    } catch (e) {
      setError(e)
    } finally {
      setSaving(false)
    }
  }

  return (
    <>
      <UnsavedChangesGuard dirty={dirty} />
      <EditorHeader title={flow.name} subtitle={`${flow.steps.length} APIs in one sequence diagram`} dirty={dirty} saving={saving}
        onSave={save} onDiscard={() => { reset(); setError(null) }}
        actions={<Button color="error" onClick={() => setDeleting(true)}>Delete…</Button>} />
      <Box sx={{ p: 3, maxWidth: 1200 }}>
        <ErrorSummary error={error} />
        <Card variant="outlined" sx={{ mb: 2 }}>
          <CardContent>
            <Stack direction="row" spacing={2} sx={{ mb: 2 }}>
              <TextField label="Name" value={draft.name} onChange={(e) => setDraft({ ...draft, name: e.target.value })} sx={{ flex: 1 }}
                error={!!errorText(error, 'name')} helperText={errorText(error, 'name')} />
              <TextField select label="Detail" value={draft.detail ?? 'FULL'} sx={{ width: 300 }}
                onChange={(e) => setDraft({ ...draft, detail: e.target.value as FlowDetail })}
                helperText={draft.detail === 'CALLS' ? 'One page: what passes between the parties' : 'Each API with its checks, lookups and saves'}>
                <MenuItem value="FULL">Every step of each API</MenuItem>
                <MenuItem value="CALLS">Calls between parties only</MenuItem>
              </TextField>
            </Stack>
            <TextField label="Description" fullWidth multiline minRows={2} value={draft.description ?? ''}
              onChange={(e) => setDraft({ ...draft, description: e.target.value })} />
          </CardContent>
        </Card>

        <Card variant="outlined" sx={{ mb: 2 }}>
          <CardContent>
            <Stack direction="row" sx={{ alignItems: 'center', mb: 1 }}>
              <Typography variant="subtitle1" sx={{ fontWeight: 600, flex: 1 }}>Steps, in order</Typography>
              <Button size="small" startIcon={<AddIcon />} disabled={!all.length}
                onClick={() => setSteps([...steps, { endpointId: (all.find((e) => !steps.some((s) => s.endpointId === e.id)) ?? all[0]).id, actor: '', note: '' }])}>
                Add an API
              </Button>
            </Stack>
            {errorText(error, 'steps') && <Alert severity="error" sx={{ mb: 1 }}>{errorText(error, 'steps')}</Alert>}
            <Table size="small" aria-label="Steps">
              <TableHead>
                <TableRow>
                  <TableCell sx={{ width: 32 }}>#</TableCell>
                  <TableCell>API</TableCell>
                  <TableCell sx={{ width: 200 }}>Who calls it (or receives it)</TableCell>
                  <TableCell>Note</TableCell>
                  <TableCell sx={{ width: 120 }} />
                </TableRow>
              </TableHead>
              <TableBody>
                {steps.map((s, i) => {
                  const e = byId.get(s.endpointId)
                  return (
                    <TableRow key={i}>
                      <TableCell>{i + 1}</TableCell>
                      <TableCell>
                        <TextField select size="small" fullWidth value={s.endpointId} error={!!errorText(error, `steps[${i}].endpointId`)}
                          onChange={(ev) => setSteps(steps.map((x, j) => (j === i ? { ...x, endpointId: ev.target.value } : x)))}
                          slotProps={{ htmlInput: { 'aria-label': `API of step ${i + 1}` } }}>
                          {all.map((x) => <MenuItem key={x.id} value={x.id}>{x.name} · {route(x)}</MenuItem>)}
                        </TextField>
                      </TableCell>
                      <TableCell>
                        <TextField size="small" fullWidth value={s.actor ?? ''} placeholder={defaultActor(e)}
                          onChange={(ev) => setSteps(steps.map((x, j) => (j === i ? { ...x, actor: ev.target.value } : x)))}
                          slotProps={{ htmlInput: { 'aria-label': `Who for step ${i + 1}` } }} />
                      </TableCell>
                      <TableCell>
                        <TextField size="small" fullWidth value={s.note ?? ''} placeholder="optional"
                          onChange={(ev) => setSteps(steps.map((x, j) => (j === i ? { ...x, note: ev.target.value } : x)))}
                          slotProps={{ htmlInput: { 'aria-label': `Note for step ${i + 1}` } }} />
                      </TableCell>
                      <TableCell align="right" sx={{ whiteSpace: 'nowrap' }}>
                        <IconButton size="small" aria-label={`Move step ${i + 1} up`} disabled={i === 0} onClick={() => move(i, -1)}><ArrowUpwardIcon fontSize="small" /></IconButton>
                        <IconButton size="small" aria-label={`Move step ${i + 1} down`} disabled={i === steps.length - 1} onClick={() => move(i, 1)}><ArrowDownwardIcon fontSize="small" /></IconButton>
                        <Tooltip title="Remove the step">
                          <IconButton size="small" aria-label={`Remove step ${i + 1}`} onClick={() => setSteps(steps.filter((_, j) => j !== i))}><DeleteOutlinedIcon fontSize="small" /></IconButton>
                        </Tooltip>
                      </TableCell>
                    </TableRow>
                  )
                })}
              </TableBody>
            </Table>
            <Typography variant="caption" color="text.secondary" component="div" sx={{ mt: 1 }}>
              Linked automatically: a message one API publishes goes to the broker once, and a later step that sends or receives the
              same channel takes it from there. Leave "who" empty for Client, Publisher or Subscribers.
            </Typography>
          </CardContent>
        </Card>

        <Typography variant="subtitle1" sx={{ fontWeight: 600, mb: 1 }}>
          Sequence diagram {dirty && <Typography component="span" variant="body2" color="warning.main">(save to update it)</Typography>}
        </Typography>
        <Box sx={{ height: 640, display: 'flex', border: 1, borderColor: 'divider', borderRadius: 1, overflow: 'hidden' }}>
          <DiagramPanel projectId={projectId} only={flow.diagramId} />
        </Box>
      </Box>
      <ConfirmDialog open={deleting} title={`Delete the flow ${flow.name}?`} onClose={() => setDeleting(false)}
        onConfirm={async () => {
          try { await api.deleteFlow(projectId, flow.id); await onChanged(); onDeleted() } catch (e) { setError(e) }
          setDeleting(false)
        }}>
        Only the flow and its diagram go; its APIs stay.
      </ConfirmDialog>
    </>
  )
}

function FromCapabilityDialog({ projectId, onClose, onCreated }: { projectId: string; onClose: () => void; onCreated: (f: Flow) => void }) {
  const capabilities = useCapabilities(projectId)
  const [capabilityId, setCapabilityId] = useState('')
  const [error, setError] = useState<unknown>(null)
  const withApis = (capabilities.data ?? []).filter((c) => c.apiCount > 0)
  const create = async () => {
    try {
      const f = await api.flowFromCapability(projectId, capabilityId)
      onClose()
      onCreated(f)
    } catch (e) {
      setError(e)
    }
  }
  return (
    <Dialog open onClose={onClose} fullWidth maxWidth="sm">
      <DialogTitle>A flow from a capability</DialogTitle>
      <DialogContent>
        <Typography variant="body2" color="text.secondary" sx={{ mb: 2 }}>
          Every API linked to the capability or below it, in the order of the capability map: within each capability, changes first,
          then messages, then reads; a message an API publishes comes right after it. Then reorder the steps and name who calls each.
        </Typography>
        <ErrorSummary error={error} />
        <TextField select fullWidth label="Capability" value={capabilityId} onChange={(e) => setCapabilityId(e.target.value)}
          helperText={withApis.length ? undefined : 'No capability has APIs linked yet'}>
          {withApis.map((c) => (
            <MenuItem key={c.id} value={c.id} sx={{ pl: 1 + c.level * 1.5 }}>L{c.level} · {c.name} ({c.apiCount} API{c.apiCount === 1 ? '' : 's'})</MenuItem>
          ))}
        </TextField>
      </DialogContent>
      <DialogActions>
        <Button onClick={onClose}>Cancel</Button>
        <Button variant="contained" disabled={!capabilityId} onClick={create}>Create the flow</Button>
      </DialogActions>
    </Dialog>
  )
}
