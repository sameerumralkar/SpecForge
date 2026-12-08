import { useEffect, useState } from 'react'
import { useQueryClient } from '@tanstack/react-query'
import {
  Alert, Box, Button, Checkbox, CircularProgress, Dialog, DialogActions, DialogContent, DialogTitle, FormControlLabel, Stack,
  TextField, Typography,
} from '@mui/material'
import { ApiError, api } from '../../api/client'
import { keys, useCodeLibraries } from '../../api/hooks'
import { useAccess, useEditLock } from '../../lib/access'
import { ErrorSummary } from '../ErrorSummary'

const mono = { fontFamily: 'ui-monospace, SFMono-Regular, Menlo, monospace', fontSize: 13 }

/**
 * The libraries of the generated code: those the design needs (shown, not changeable), and those the project adds,
 * from the catalogue or as Maven coordinates.
 */
export function LibrariesDialog({ projectId, open, onClose }: { projectId: string; open: boolean; onClose: () => void }) {
  const libs = useCodeLibraries(projectId)
  const client = useQueryClient()
  const lock = useEditLock()
  const access = useAccess()
  const [keysChosen, setKeysChosen] = useState<string[]>([])
  const [custom, setCustom] = useState('')
  const [error, setError] = useState<unknown>(null)
  const [saving, setSaving] = useState(false)
  const readOnly = lock.locked || !access.can('PROJECT_SETTINGS')

  useEffect(() => {
    if (!open || !libs.data) return
    setKeysChosen(libs.data.chosen.filter((c) => !c.includes(':')))
    setCustom(libs.data.chosen.filter((c) => c.includes(':')).join('\n'))
    setError(null)
  }, [open, libs.data])

  const customLines = custom.split('\n').map((l) => l.trim()).filter(Boolean)
  const save = async () => {
    setSaving(true)
    try {
      await api.setCodeLibraries(projectId, [...keysChosen, ...customLines])
      await Promise.all([
        client.invalidateQueries({ queryKey: keys.codeLibraries(projectId) }),
        client.invalidateQueries({ queryKey: keys.code(projectId) }),
        client.invalidateQueries({ queryKey: keys.project(projectId) }),
      ])
      onClose()
    } catch (e) {
      setError(e)
    } finally {
      setSaving(false)
    }
  }
  // Errors are reported per entry: catalogue keys come first, then the coordinates.
  const customErrors = error instanceof ApiError
    ? error.errors.filter((e) => /^libraries\[\d+]$/.test(e.field))
      .map((e) => {
        const i = Number(e.field.slice(10, -1)) - keysChosen.length
        return i >= 0 ? `${customLines[i]}: ${e.message}` : e.message
      })
    : []

  return (
    <Dialog open={open} onClose={onClose} maxWidth="md" fullWidth>
      <DialogTitle>Libraries of the generated code</DialogTitle>
      <DialogContent>
        {!libs.data ? <CircularProgress /> : (
          <Stack spacing={2.5}>
            {readOnly && <Alert severity="info">{lock.reason ?? 'Your role lets you view the libraries, not change them.'}</Alert>}
            <Box>
              <Typography variant="subtitle2" gutterBottom>Add to every build of this project</Typography>
              {libs.data.catalog.map((l) => (
                <FormControlLabel key={l.key} sx={{ display: 'flex', alignItems: 'flex-start', mb: 1 }}
                  control={<Checkbox size="small" sx={{ pt: 0.25 }} disabled={readOnly} checked={keysChosen.includes(l.key)}
                    onChange={(e) => setKeysChosen(e.target.checked ? [...keysChosen, l.key] : keysChosen.filter((k) => k !== l.key))} />}
                  label={
                    <Box>
                      <Typography variant="body2" sx={{ fontWeight: 600 }}>{l.label}</Typography>
                      <Typography variant="body2" color="text.secondary">{l.description}</Typography>
                      <Typography variant="caption" color="text.secondary" sx={mono}>
                        {l.dependencies.map((d) => `${d.groupId}:${d.artifactId}`).join(', ')}
                      </Typography>
                    </Box>
                  } />
              ))}
            </Box>
            <TextField label="Other libraries (Maven coordinates, one per line)" multiline minRows={2} disabled={readOnly}
              value={custom} onChange={(e) => setCustom(e.target.value)} placeholder={'org.apache.commons:commons-lang3:3.17.0\ncom.jayway.jsonpath:json-path'}
              slotProps={{ htmlInput: { style: mono } }}
              error={customErrors.length > 0}
              helperText={customErrors.length ? customErrors.join(' · ')
                : 'group:artifact for a library Spring Boot manages, group:artifact:version otherwise; add :runtime, :provided or :test for a scope'} />
            {!customErrors.length && <ErrorSummary error={error} />}
            <Box>
              <Typography variant="subtitle2" gutterBottom>In the generated pom.xml now ({libs.data.required.length})</Typography>
              <Box component="ul" sx={{ m: 0, pl: 2.5 }}>
                {libs.data.required.map((r) => (
                  <li key={r.coordinates}>
                    <Typography variant="body2"><Box component="span" sx={mono}>{r.coordinates}</Box> — {r.reason}</Typography>
                  </li>
                ))}
              </Box>
            </Box>
          </Stack>
        )}
      </DialogContent>
      <DialogActions>
        <Button onClick={onClose}>{readOnly ? 'Close' : 'Cancel'}</Button>
        {!readOnly && <Button variant="contained" disabled={saving || !libs.data} onClick={save}>{saving ? 'Saving…' : 'Save'}</Button>}
      </DialogActions>
    </Dialog>
  )
}
