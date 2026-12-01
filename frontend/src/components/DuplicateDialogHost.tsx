import { useEffect, useRef, useState } from 'react'
import { Alert, Button, Dialog, DialogActions, DialogContent, DialogTitle, List, ListItem, ListItemIcon, ListItemText, Typography } from '@mui/material'
import ContentCopyIcon from '@mui/icons-material/ContentCopy'
import type { Duplicate } from '../api/client'
import { setDuplicateAsker } from '../lib/duplicates'

/**
 * Asks, when a save looks like a duplicate of something already there, whether to save anyway. Mounted once,
 * at the top of the app; {@link saveChecked} opens it.
 */
export function DuplicateDialogHost() {
  const [question, setQuestion] = useState<{ what: string; duplicates: Duplicate[] } | null>(null)
  const answer = useRef<((yes: boolean) => void) | null>(null)

  useEffect(() => {
    setDuplicateAsker((what, duplicates) => new Promise<boolean>((resolve) => {
      answer.current = resolve
      setQuestion({ what, duplicates })
    }))
    return () => setDuplicateAsker(async () => false)
  }, [])

  const reply = (yes: boolean) => {
    answer.current?.(yes)
    answer.current = null
    setQuestion(null)
  }

  return (
    <Dialog open={!!question} onClose={() => reply(false)} maxWidth="sm" fullWidth aria-labelledby="duplicate-title">
      <DialogTitle id="duplicate-title">Possible duplicate</DialogTitle>
      <DialogContent>
        <Alert severity="warning" sx={{ mb: 1.5 }}>
          {question?.what} looks like something that is already there.
        </Alert>
        <List dense aria-label="Look-alikes">
          {question?.duplicates.map((d, i) => (
            <ListItem key={i} disableGutters>
              <ListItemIcon sx={{ minWidth: 32 }}><ContentCopyIcon fontSize="small" color="warning" /></ListItemIcon>
              <ListItemText primary={d.message} />
            </ListItem>
          ))}
        </List>
        <Typography variant="body2" color="text.secondary">
          Reuse what is there if it is the same thing, or change this one so it differs. Save anyway if they really are different things that
          happen to look alike.
        </Typography>
      </DialogContent>
      <DialogActions>
        <Button onClick={() => reply(false)}>Go back and change it</Button>
        <Button variant="contained" color="warning" onClick={() => reply(true)}>Save anyway</Button>
      </DialogActions>
    </Dialog>
  )
}
