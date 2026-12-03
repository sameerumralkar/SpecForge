import { useState } from 'react'
import { useNavigate } from 'react-router'
import { Alert, Button, Stack } from '@mui/material'
import type { Project } from '../../api/types'
import { useAccess } from '../../lib/access'
import { StartChangeDialog } from './StartChangeDialog'
import { STATUS_LABEL } from './changeLabels'

/**
 * The strip above a project under four-eyes approval: on a live project, how to change it (or whose change is open); on a
 * working copy, which change it belongs to and where that change stands.
 */
export function ChangeBanner({ project }: { project: Project }) {
  const access = useAccess()
  const navigate = useNavigate()
  const [starting, setStarting] = useState(false)
  if (!access.approval) return null
  const change = project.openChange
  const what = project.library ? 'The shared library' : project.name

  if (project.draft) {
    const mine = change && access.isMe(change.maker)
    const status = change ? STATUS_LABEL[change.status] : 'closed'
    return (
      <Alert severity={change?.status === 'REJECTED' ? 'warning' : 'info'} variant="filled" sx={{ borderRadius: 0, py: 0 }}
        action={change && <Button color="inherit" size="small" onClick={() => navigate(`/changes/${change.id}`)}>
          {mine && change.status !== 'SUBMITTED' ? 'Review and submit' : 'Open the change'}
        </Button>}>
        {change?.libraryDraft || change?.kind === 'UPDATE' ? 'Working copy' : 'New project, not live yet'}
        {change?.title ? ` · ${change.title}` : ''} · {status}
        {change && !mine ? ` · by ${change.maker}` : ''}
        {mine && change?.status === 'REJECTED' ? ' · the checker asked for changes' : ''}
      </Alert>
    )
  }

  const canStart = access.can('CHANGE_SUBMIT')
  let message: string
  let action = null
  if (change) {
    const mine = access.isMe(change.maker)
    message = mine ? `${what} is live. You have a change open on it (${STATUS_LABEL[change.status]}).`
      : `${what} is live. ${change.maker} has a change open on it (${STATUS_LABEL[change.status]}).`
    action = mine && change.draftId
      ? <Button color="inherit" size="small" onClick={() => navigate(`/projects/${change.draftId}`)}>Open my working copy</Button>
      : <Button color="inherit" size="small" onClick={() => navigate(`/changes/${change.id}`)}>View the change</Button>
  } else if (access.can('DIRECT_EDIT')) {
    message = `${what} is live. You may change it directly: your edits take effect at once, without approval.`
  } else {
    message = `${what} is live: changes need a checker's approval.`
    if (canStart) action = <Button color="inherit" size="small" onClick={() => setStarting(true)}>Start a change</Button>
  }
  return (
    <>
      <Alert severity="success" sx={{ borderRadius: 0, py: 0 }} action={<Stack direction="row" spacing={1}>{action}</Stack>}>{message}</Alert>
      <StartChangeDialog project={project} open={starting} onClose={() => setStarting(false)} />
    </>
  )
}
