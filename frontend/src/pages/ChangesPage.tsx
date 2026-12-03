import { lazy, Suspense, useState } from 'react'
import { useNavigate, useParams } from 'react-router'
import {
  Alert, Box, Button, Card, CardContent, Chip, CircularProgress, Dialog, DialogActions, DialogContent, DialogTitle, List,
  ListItemButton, ListItemText, Stack, Tab, Tabs, TextField, Typography,
} from '@mui/material'
import ExpandMoreIcon from '@mui/icons-material/ExpandMore'
import ChevronRightIcon from '@mui/icons-material/ChevronRight'
import { useQueryClient } from '@tanstack/react-query'
import { api } from '../api/client'
import { useChange, useChanges } from '../api/hooks'
import type { Change, DiffItem } from '../api/types'
import { ErrorSummary } from '../components/ErrorSummary'
import { useAccess } from '../lib/access'
import { KIND_LABEL, STATUS_COLOR, STATUS_LABEL } from '../components/changes/changeLabels'

const CodeDiff = lazy(() => import('../components/CodeDiff'))

/** Four-eyes approval: the changes being worked on or waiting for approval (or all), and one change in detail. */
export function ChangesPage() {
  const { changeId } = useParams()
  const [scope, setScope] = useState<'open' | 'all'>('open')
  const changes = useChanges(scope)
  const navigate = useNavigate()
  const access = useAccess()
  const waiting = (changes.data ?? []).filter((c) => c.canApprove).length
  return (
    <Box sx={{ display: 'flex', flex: 1, minWidth: 0, minHeight: 0 }}>
      <Box component="nav" sx={{ width: 340, flexShrink: 0, borderRight: 1, borderColor: 'divider', overflow: 'auto', bgcolor: 'background.paper' }}>
        <Box sx={{ px: 2, pt: 2 }}>
          <Typography variant="h6">Changes</Typography>
          <Typography variant="body2" color="text.secondary">
            {access.can('CHANGE_APPROVE') && waiting > 0 ? `${waiting} waiting for you to approve` : 'Live projects change only when a checker approves.'}
          </Typography>
        </Box>
        <Tabs value={scope} onChange={(_, v) => setScope(v)} sx={{ px: 1 }}>
          <Tab value="open" label="Open" />
          <Tab value="all" label="All" />
        </Tabs>
        {changes.isPending && <CircularProgress sx={{ m: 2 }} size={24} />}
        {changes.data?.length === 0 && <Typography color="text.secondary" sx={{ p: 2 }}>No {scope === 'open' ? 'open ' : ''}changes.</Typography>}
        <List dense>
          {changes.data?.map((c) => (
            <ListItemButton key={c.id} selected={c.id === changeId} onClick={() => navigate(`/changes/${c.id}`)}>
              <ListItemText
                primary={<Stack direction="row" spacing={1} sx={{ alignItems: 'center' }}>
                  <Typography variant="body2" noWrap sx={{ flex: 1, fontWeight: c.canApprove ? 600 : 400 }}>{c.title ?? c.projectName}</Typography>
                  <Chip size="small" label={STATUS_LABEL[c.status]} color={STATUS_COLOR[c.status]} />
                </Stack>}
                secondary={`${KIND_LABEL[c.kind]} · ${c.library ? 'Shared library' : c.projectName} · ${c.mine ? 'you' : c.maker}`} />
            </ListItemButton>
          ))}
        </List>
      </Box>
      <Box component="main" sx={{ flex: 1, minWidth: 0, overflow: 'auto' }}>
        {changeId ? <ChangeDetail key={changeId} id={changeId} />
          : <Typography color="text.secondary" sx={{ p: 3 }}>Choose a change to see what it does.</Typography>}
      </Box>
    </Box>
  )
}

function ChangeDetail({ id }: { id: string }) {
  const change = useChange(id)
  const client = useQueryClient()
  const navigate = useNavigate()
  const [error, setError] = useState<unknown>(null)
  const [deciding, setDeciding] = useState<'approve' | 'reject' | null>(null)
  if (change.isPending) return <CircularProgress sx={{ m: 3 }} />
  if (!change.data) return <Box sx={{ p: 3 }}><ErrorSummary error={change.error} /></Box>
  const c = change.data

  const act = async (call: () => Promise<Change>, after?: (c: Change) => void) => {
    try {
      const updated = await call()
      setError(null)
      client.setQueryData(['changes', 'one', id], updated)
      await client.invalidateQueries({ queryKey: ['changes'] })
      await client.invalidateQueries({ queryKey: ['projects'] })
      await client.invalidateQueries({ queryKey: ['library'] })
      after?.(updated)
    } catch (e) {
      setError(e)
    }
  }

  return (
    <Box sx={{ p: 3, maxWidth: 1100 }}>
      <Stack direction="row" spacing={1} sx={{ alignItems: 'center', mb: 0.5 }}>
        <Typography variant="h5" sx={{ flex: 1 }}>{c.title ?? c.projectName}</Typography>
        <Chip label={STATUS_LABEL[c.status]} color={STATUS_COLOR[c.status]} />
      </Stack>
      <Typography color="text.secondary" sx={{ mb: 2 }}>
        {KIND_LABEL[c.kind]} · {c.library ? 'the shared library' : c.projectName} · by {c.mine ? 'you' : c.maker}, {new Date(c.createdAt).toLocaleString()}
        {c.submittedAt && ` · submitted ${new Date(c.submittedAt).toLocaleString()}`}
      </Typography>
      {c.description && <Typography sx={{ mb: 2, whiteSpace: 'pre-wrap' }}>{c.description}</Typography>}
      {c.decisionComment && (
        <Alert severity={c.status === 'REJECTED' ? 'warning' : 'info'} sx={{ mb: 2 }}>
          <strong>{c.checker}</strong>{c.status === 'REJECTED' ? ' sent it back: ' : ': '}{c.decisionComment}
        </Alert>
      )}
      {c.status === 'APPROVED' && !c.decisionComment && <Alert severity="success" sx={{ mb: 2 }}>Approved by {c.checker}{c.decidedAt && `, ${new Date(c.decidedAt).toLocaleString()}`}.</Alert>}
      {c.stale && <Alert severity="error" sx={{ mb: 2 }}>The live project was changed after this change started, so approving it would undo those changes. The maker should cancel it and start again.</Alert>}
      <ErrorSummary error={error} />

      <Stack direction="row" spacing={1} sx={{ mb: 3, flexWrap: 'wrap', rowGap: 1 }}>
        {c.draftId && <Button variant="outlined" onClick={() => navigate(`/projects/${c.draftId}`)}>{c.canEdit ? 'Edit the working copy' : 'Open the working copy'}</Button>}
        {c.projectId && c.status !== 'APPROVED' && <Button onClick={() => navigate(`/projects/${c.projectId}`)}>Open the live project</Button>}
        {c.status === 'APPROVED' && c.projectId && <Button variant="outlined" onClick={() => navigate(`/projects/${c.projectId}`)}>Open the project</Button>}
        <Box sx={{ flex: 1 }} />
        {c.mine && (c.status === 'DRAFT' || c.status === 'REJECTED') && c.kind !== 'DELETE' &&
          <Button variant="contained" onClick={() => act(() => api.submitChange(id))}>Submit for approval</Button>}
        {c.mine && c.status === 'REJECTED' && c.kind === 'DELETE' &&
          <Button variant="contained" onClick={() => act(() => api.submitChange(id))}>Ask again</Button>}
        {c.mine && c.status === 'SUBMITTED' && c.kind !== 'DELETE' && <Button onClick={() => act(() => api.withdrawChange(id))}>Withdraw to edit</Button>}
        {(c.mine && ['DRAFT', 'SUBMITTED', 'REJECTED'].includes(c.status)) &&
          <Button color="error" onClick={() => act(() => api.cancelChange(id), () => navigate('/changes'))}>Cancel the change</Button>}
        {c.canApprove && <>
          <Button color="warning" variant="outlined" onClick={() => setDeciding('reject')}>Send back…</Button>
          <Button color="success" variant="contained" disabled={c.stale} onClick={() => setDeciding('approve')}>Approve…</Button>
        </>}
      </Stack>

      <Summary change={c} />
      <Items items={c.items ?? []} />

      <DecideDialog kind={deciding} change={c} onClose={() => setDeciding(null)}
        onDecide={(comment) => act(() => deciding === 'approve' ? api.approveChange(id, comment) : api.rejectChange(id, comment), () => setDeciding(null))} />
    </Box>
  )
}

function Summary({ change }: { change: Change }) {
  const s = change.summary
  if (!s) return null
  const parts = [s.added && `${s.added} added`, s.changed && `${s.changed} changed`, s.removed && `${s.removed} removed`].filter(Boolean)
  return (
    <Typography variant="subtitle1" sx={{ fontWeight: 600, mb: 1 }}>
      {change.status === 'CANCELLED' ? 'Cancelled: nothing changed.' : parts.length ? `What it does: ${parts.join(', ')}` : 'Nothing has changed yet.'}
    </Typography>
  )
}

const CHANGE_COLOR = { ADDED: 'success', REMOVED: 'error', CHANGED: 'warning' } as const

/** Every changed item, by section; open one to see its content before and after. */
function Items({ items }: { items: DiffItem[] }) {
  const [open, setOpen] = useState<string | null>(null)
  const sections = [...new Set(items.map((i) => i.section))]
  return (
    <Stack spacing={2}>
      {sections.map((section) => (
        <Card key={section} variant="outlined">
          <CardContent sx={{ pb: '8px !important' }}>
            <Typography variant="subtitle2" color="text.secondary" gutterBottom>{section}</Typography>
            {items.filter((i) => i.section === section).map((i) => {
              const key = `${i.section}/${i.key}`
              const shown = open === key
              return (
                <Box key={key}>
                  <Stack direction="row" spacing={1} sx={{ alignItems: 'center', cursor: 'pointer', py: 0.5 }} onClick={() => setOpen(shown ? null : key)}
                    role="button" aria-expanded={shown} aria-label={`${i.change.toLowerCase()} ${i.key}`}>
                    {shown ? <ExpandMoreIcon fontSize="small" /> : <ChevronRightIcon fontSize="small" />}
                    <Typography variant="body2" sx={{ flex: 1 }}>{i.key}</Typography>
                    {i.toVersion != null && i.change !== 'REMOVED' && (
                      <Typography variant="caption" color="text.secondary" aria-label={`versions of ${i.key}`}>
                        {i.fromVersion != null ? `v${i.fromVersion} → v${i.toVersion}` : `new · v${i.toVersion}`}
                      </Typography>
                    )}
                    <Chip size="small" variant="outlined" color={CHANGE_COLOR[i.change]} label={i.change.toLowerCase()} />
                  </Stack>
                  {shown && (
                    <Box sx={{ height: 320, border: 1, borderColor: 'divider', mb: 1 }}>
                      <Suspense fallback={<CircularProgress size={20} sx={{ m: 2 }} />}>
                        <CodeDiff language="json" before={i.before == null ? '' : JSON.stringify(i.before, null, 2)}
                          after={i.after == null ? '' : JSON.stringify(i.after, null, 2)} />
                      </Suspense>
                    </Box>
                  )}
                </Box>
              )
            })}
          </CardContent>
        </Card>
      ))}
    </Stack>
  )
}

function DecideDialog({ kind, change, onClose, onDecide }: {
  kind: 'approve' | 'reject' | null
  change: Change
  onClose: () => void
  onDecide: (comment: string) => void
}) {
  const [comment, setComment] = useState('')
  const approving = kind === 'approve'
  return (
    <Dialog open={!!kind} onClose={onClose} fullWidth maxWidth="sm">
      <DialogTitle>{approving ? `Approve “${change.title ?? change.projectName}”?` : 'Send it back to the maker'}</DialogTitle>
      <DialogContent>
        <Typography variant="body2" color="text.secondary" sx={{ mb: 2 }}>
          {approving
            ? change.kind === 'DELETE' ? `${change.projectName} and everything in it is deleted.`
              : change.kind === 'CREATE' ? `${change.projectName} becomes a live project.`
                : `The live ${change.library ? 'shared library' : 'project'} is replaced by the working copy.`
            : `${change.maker} sees your comment and can rework the change and submit it again.`}
        </Typography>
        <TextField label={approving ? 'Comment (optional)' : 'What needs to change?'} value={comment} onChange={(e) => setComment(e.target.value)}
          multiline minRows={3} fullWidth required={!approving} autoFocus />
      </DialogContent>
      <DialogActions>
        <Button onClick={onClose}>Cancel</Button>
        <Button variant="contained" color={approving ? 'success' : 'warning'} disabled={!approving && !comment.trim()} onClick={() => onDecide(comment.trim())}>
          {approving ? 'Approve' : 'Send back'}
        </Button>
      </DialogActions>
    </Dialog>
  )
}
