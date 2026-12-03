import { lazy, Suspense, useState } from 'react'
import { useNavigate } from 'react-router'
import {
  Box, Button, Chip, CircularProgress, Dialog, DialogActions, DialogContent, DialogTitle, List, ListItemButton, ListItemText, Stack, Tooltip,
  Typography,
} from '@mui/material'
import HistoryIcon from '@mui/icons-material/History'
import { useQuery } from '@tanstack/react-query'
import { api } from '../../api/client'
import { useVersions } from '../../api/hooks'
import type { ItemKind } from '../../api/types'

const CodeDiff = lazy(() => import('../CodeDiff'))

const KIND_LABEL: Record<ItemKind, string> = {
  CAPABILITY: 'capability', ENDPOINT: 'endpoint', OBJECT: 'object', FIELD: 'field', ERROR_CODE: 'error code', TABLE: 'table', VIEW: 'view',
}

/**
 * The item's current version ("v3"); click it for the item's history. In a working copy, the live version: approving the
 * change gives a changed item the next one. Nothing for an item that isn't live yet.
 */
export function VersionChip({ projectId, kind, itemKey }: { projectId: string; kind: ItemKind; itemKey: string }) {
  const versions = useVersions(projectId)
  const [open, setOpen] = useState(false)
  const v = versions.data?.items.find((i) => i.kind === kind && i.key.toLowerCase() === itemKey.toLowerCase())
  if (!v || v.removed) {
    return versions.data?.workingCopy
      ? <Tooltip title="Not live yet: it gets version 1 when the change is approved"><Chip size="small" variant="outlined" label="new" /></Tooltip>
      : null
  }
  const when = new Date(v.changedAt).toLocaleString()
  return (
    <>
      <Tooltip title={`Version ${v.version}${versions.data?.workingCopy ? ' (live)' : ''}: ${when}${v.changedBy ? ` by ${v.changedBy}` : ''}. Click for its history.`}>
        <Chip size="small" variant="outlined" color="primary" icon={<HistoryIcon />} label={`v${v.version}`} onClick={() => setOpen(true)}
          aria-label={`Version ${v.version}`} />
      </Tooltip>
      {open && <VersionHistoryDialog projectId={projectId} kind={kind} itemKey={itemKey} onClose={() => setOpen(false)} />}
    </>
  )
}

/** Every version of one item: who changed it, when, and from which change; and what each version changed. */
export function VersionHistoryDialog({ projectId, kind, itemKey, onClose }: { projectId: string; kind: ItemKind; itemKey: string; onClose: () => void }) {
  const history = useQuery({ queryKey: ['projects', projectId, 'versions', kind, itemKey], queryFn: () => api.versionHistory(projectId, kind, itemKey), staleTime: 0 })
  const navigate = useNavigate()
  const [selected, setSelected] = useState(0)
  const entries = history.data ?? []
  const shown = entries[selected]
  const previous = entries[selected + 1]
  const json = (x: unknown) => (x == null ? '' : JSON.stringify(x, null, 2))
  return (
    <Dialog open onClose={onClose} fullWidth maxWidth="lg">
      <DialogTitle>History of the {KIND_LABEL[kind]} {itemKey}</DialogTitle>
      <DialogContent sx={{ display: 'flex', gap: 2, minHeight: 440 }}>
        {history.isPending ? <CircularProgress /> : (
          <>
            <List dense sx={{ width: 280, flexShrink: 0, borderRight: 1, borderColor: 'divider' }} aria-label="Versions">
              {entries.map((e, i) => (
                <ListItemButton key={e.version} selected={i === selected} onClick={() => setSelected(i)}>
                  <ListItemText
                    primary={`Version ${e.version}${e.removed ? ' · removed' : ''}${i === 0 && !e.removed ? ' · current' : ''}`}
                    secondary={<>{new Date(e.changedAt).toLocaleString()}{e.changedBy && ` · ${e.changedBy}`}{e.note && <><br />{e.note}</>}</>} />
                </ListItemButton>
              ))}
            </List>
            <Box sx={{ flex: 1, minWidth: 0, display: 'flex', flexDirection: 'column' }}>
              {shown && (
                <Stack direction="row" spacing={1} sx={{ alignItems: 'center', mb: 1 }}>
                  <Typography variant="subtitle2" sx={{ flex: 1 }}>
                    {shown.removed ? `Removed in version ${shown.version}` : previous ? `Version ${previous.version} → ${shown.version}` : `Version ${shown.version}: first version`}
                  </Typography>
                  {shown.changeId && <Button size="small" onClick={() => { onClose(); navigate(`/changes/${shown.changeId}`) }}>Open the change</Button>}
                </Stack>
              )}
              <Box sx={{ flex: 1, minHeight: 380, border: 1, borderColor: 'divider' }}>
                {shown && (
                  <Suspense fallback={<CircularProgress size={20} sx={{ m: 2 }} />}>
                    <CodeDiff language="json" before={json(shown.removed ? shown.content : previous?.content)} after={shown.removed ? '' : json(shown.content)} />
                  </Suspense>
                )}
              </Box>
            </Box>
          </>
        )}
      </DialogContent>
      <DialogActions><Button onClick={onClose}>Close</Button></DialogActions>
    </Dialog>
  )
}
