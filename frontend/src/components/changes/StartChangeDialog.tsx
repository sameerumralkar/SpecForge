import { useState } from 'react'
import { useNavigate } from 'react-router'
import { Alert, Button, Dialog, DialogActions, DialogContent, DialogTitle, Stack, TextField, Typography } from '@mui/material'
import { useQueryClient } from '@tanstack/react-query'
import { api } from '../../api/client'
import type { ChangeKind, Project } from '../../api/types'
import { ErrorSummary } from '../ErrorSummary'

/**
 * Starts a change on a live project. UPDATE makes a working copy to edit (and opens it); DELETE asks for the project to be
 * deleted, and goes straight to the checkers.
 */
export function StartChangeDialog({ project, kind = 'UPDATE', open, onClose, openPath = '' }: {
  project: Project
  kind?: ChangeKind
  open: boolean
  onClose: () => void
  /** Where to go in the working copy once it is made, e.g. "/flows" (default: its overview). */
  openPath?: string
}) {
  const navigate = useNavigate()
  const client = useQueryClient()
  const [title, setTitle] = useState('')
  const [description, setDescription] = useState('')
  const [error, setError] = useState<unknown>(null)
  const [busy, setBusy] = useState(false)
  const deleting = kind === 'DELETE'

  const start = async () => {
    setBusy(true)
    try {
      const change = await api.startChange(project.id, kind, title, description)
      await client.invalidateQueries({ queryKey: ['changes'] })
      await client.invalidateQueries({ queryKey: ['projects'] })
      onClose()
      navigate(change.draftId ? `/projects/${change.draftId}${openPath}` : `/changes/${change.id}`)
    } catch (e) {
      setError(e)
    } finally {
      setBusy(false)
    }
  }

  return (
    <Dialog open={open} onClose={onClose} fullWidth maxWidth="sm">
      <DialogTitle>{deleting ? `Ask to delete ${project.name}` : `Start a change to ${project.name}`}</DialogTitle>
      <DialogContent>
        <Stack spacing={2} sx={{ mt: 1 }}>
          {deleting
            ? <Alert severity="warning">A checker must approve this. Once approved, the project and everything in it is deleted.</Alert>
            : <Typography variant="body2" color="text.secondary">
                You get a working copy of {project.library ? 'the shared library' : 'the project'} to edit. Nothing changes for
                anyone else until you submit it and a checker approves it.
              </Typography>}
          <ErrorSummary error={error} />
          <TextField label="What is it for?" value={title} onChange={(e) => setTitle(e.target.value)} placeholder={deleting ? `Delete ${project.name}` : 'e.g. Add card refunds'}
            slotProps={{ htmlInput: { maxLength: 200 } }} autoFocus />
          <TextField label="Details for the checker (optional)" value={description} onChange={(e) => setDescription(e.target.value)} multiline minRows={3}
            slotProps={{ htmlInput: { maxLength: 4000 } }} />
        </Stack>
      </DialogContent>
      <DialogActions>
        <Button onClick={onClose}>Cancel</Button>
        <Button variant="contained" color={deleting ? 'error' : 'primary'} onClick={start} disabled={busy}>
          {deleting ? 'Ask for deletion' : 'Start the change'}
        </Button>
      </DialogActions>
    </Dialog>
  )
}
