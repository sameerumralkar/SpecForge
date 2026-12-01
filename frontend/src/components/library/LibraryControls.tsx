import { useMemo, useState } from 'react'
import {
  Alert, Box, Button, Checkbox, Chip, CircularProgress, Dialog, DialogActions, DialogContent, DialogTitle, IconButton, InputAdornment,
  List, ListItemButton, ListItemIcon, ListItemText, Snackbar, Tab, Tabs, TextField, Tooltip, Typography,
} from '@mui/material'
import LocalLibraryOutlinedIcon from '@mui/icons-material/LocalLibraryOutlined'
import LibraryAddOutlinedIcon from '@mui/icons-material/LibraryAddOutlined'
import SearchIcon from '@mui/icons-material/Search'
import { useQueryClient } from '@tanstack/react-query'
import { api } from '../../api/client'
import { useErrorCodes, useFieldDefinitions, useLibrary, usePayloads, useProject } from '../../api/hooks'
import type { CopyResult, LibrarySelection } from '../../api/types'
import { ErrorSummary } from '../ErrorSummary'
import { fieldSummary } from '../../lib/inventory'

export type LibraryKind = 'objects' | 'fields' | 'codes'

const KINDS: { id: LibraryKind; label: string }[] = [
  { id: 'objects', label: 'Objects' }, { id: 'fields', label: 'Fields' }, { id: 'codes', label: 'Error codes' },
]

/** "Copied 3 (Money, Order, PAY-001), reused 1, 1 renamed: …". */
export function describeCopy(r: CopyResult): string {
  const parts: string[] = []
  if (r.created.length) parts.push(`copied ${r.created.join(', ')}`)
  if (r.reused.length) parts.push(`already there: ${r.reused.join(', ')}`)
  if (r.renamed.length) parts.push(`renamed: ${r.renamed.join('; ')}`)
  return parts.length ? parts.join(' · ') : 'Nothing to copy.'
}

const useRefreshLibrary = () => {
  const client = useQueryClient()
  return async (projectId: string) => {
    await client.invalidateQueries({ queryKey: ['projects', projectId] })
    await client.invalidateQueries({ queryKey: ['library'] })
  }
}

/**
 * The library's part of an inventory page. In a project: "Add from library…", which copies library items in. In
 * the shared library itself: a note saying what the library is.
 */
export function LibraryControls({ projectId, kind }: { projectId: string; kind: LibraryKind }) {
  const project = useProject(projectId)
  const [open, setOpen] = useState(false)
  if (!project.data) return null
  if (project.data.library) return null
  return (
    <>
      <Tooltip describeChild title="Copy fields, objects and error codes from the shared library into this project">
        <Button variant="outlined" startIcon={<LocalLibraryOutlinedIcon />} onClick={() => setOpen(true)} sx={{ flexShrink: 0, whiteSpace: 'nowrap' }}>
          Add from library…
        </Button>
      </Tooltip>
      {open && <LibraryPicker projectId={projectId} projectName={project.data.name} initial={kind} onClose={() => setOpen(false)} />}
    </>
  )
}

/** A note at the top of the library's own inventory pages. */
export function LibraryNotice({ projectId }: { projectId: string }) {
  const project = useProject(projectId)
  if (!project.data?.library) return null
  return (
    <Alert severity="info" icon={<LocalLibraryOutlinedIcon />} sx={{ mb: 2 }}>
      This is the <b>shared library</b>: items here can be copied into any project with <b>Add from library…</b> on the project's
      inventory pages. Changing an item here doesn't change the projects that copied it. <b>Used in</b> shows which projects did.
    </Alert>
  )
}

/** One item's library status: in a project, linked to the library or "Add to library"; in the library, where it is used. */
export function LibraryMark({ projectId, kind, id, name, libraryId }: { projectId: string; kind: LibraryKind; id: string; name: string; libraryId?: string | null }) {
  const project = useProject(projectId)
  const library = useLibrary()
  const refresh = useRefreshLibrary()
  const [message, setMessage] = useState<string | null>(null)
  if (!project.data) return null

  if (project.data.library) {
    const users = library.data?.usage.find((u) => u.libraryId === id)?.projects ?? []
    return (
      <Tooltip title={users.length ? `Used in: ${users.map((u) => u.name).join(', ')}` : 'No project has copied it yet'}>
        <Chip size="small" variant="outlined" color={users.length ? 'primary' : 'default'} sx={{ height: 20, fontSize: 11 }}
          label={users.length ? `Used in ${users.length} project${users.length === 1 ? '' : 's'}` : 'Not used yet'} />
      </Tooltip>
    )
  }
  if (libraryId) {
    return (
      <Tooltip title="Linked to the shared library: copied from it, or added to it">
        <Chip size="small" icon={<LocalLibraryOutlinedIcon sx={{ fontSize: '14px !important' }} />} label="Library" color="primary" variant="outlined"
          sx={{ height: 20, fontSize: 11 }} aria-label={`${name} is in the shared library`} />
      </Tooltip>
    )
  }
  const add = async () => {
    const selection: LibrarySelection = kind === 'objects' ? { objectIds: [id] } : kind === 'fields' ? { fieldIds: [id] } : { errorCodeIds: [id] }
    try {
      const r = await api.addToLibrary(projectId, selection)
      setMessage(`Added to the shared library: ${describeCopy(r)}`)
      await refresh(projectId)
    } catch (e) {
      setMessage(e instanceof Error ? e.message : String(e))
    }
  }
  return (
    <>
      <Tooltip title="Add to the shared library, so other projects can use it">
        <IconButton size="small" aria-label={`Add ${name} to the library`} onClick={add}><LibraryAddOutlinedIcon fontSize="small" /></IconButton>
      </Tooltip>
      <Snackbar open={!!message} autoHideDuration={6000} onClose={() => setMessage(null)} message={message} />
    </>
  )
}

/** Picks library items to copy into a project, by kind, with search; says which are already in the project. */
function LibraryPicker({ projectId, projectName, initial, onClose }: { projectId: string; projectName: string; initial: LibraryKind; onClose: () => void }) {
  const library = useLibrary()
  const libId = library.data?.projectId
  const libObjects = usePayloads(libId ?? '')
  const libFields = useFieldDefinitions(libId)
  const libCodes = useErrorCodes(libId)
  const ownObjects = usePayloads(projectId)
  const ownFields = useFieldDefinitions(projectId)
  const ownCodes = useErrorCodes(projectId)
  const refresh = useRefreshLibrary()
  const [kind, setKind] = useState<LibraryKind>(initial)
  const [query, setQuery] = useState('')
  const [chosen, setChosen] = useState<Record<LibraryKind, Set<string>>>({ objects: new Set(), fields: new Set(), codes: new Set() })
  const [result, setResult] = useState<CopyResult | null>(null)
  const [error, setError] = useState<unknown>(null)
  const [busy, setBusy] = useState(false)

  const linked = useMemo(() => new Set([...(ownObjects.data ?? []), ...(ownFields.data ?? []), ...(ownCodes.data ?? [])]
    .map((x) => x.libraryId).filter(Boolean) as string[]), [ownObjects.data, ownFields.data, ownCodes.data])

  const items = useMemo(() => {
    const q = query.trim().toLowerCase()
    const all = kind === 'objects'
      ? (libObjects.data ?? []).map((p) => ({ id: p.id, name: p.name, detail: `${p.fields.length} field${p.fields.length === 1 ? '' : 's'}: ${p.fields.map((f) => f.name).join(', ')}` }))
      : kind === 'fields'
        ? (libFields.data ?? []).map((d) => ({ id: d.id, name: d.field.name, detail: fieldSummary(d.field) }))
        : (libCodes.data ?? []).map((c) => ({ id: c.id, name: c.code, detail: `${c.status} · ${c.message}` }))
    return all.filter((i) => !q || `${i.name} ${i.detail}`.toLowerCase().includes(q))
  }, [kind, query, libObjects.data, libFields.data, libCodes.data])

  const count = chosen.objects.size + chosen.fields.size + chosen.codes.size
  const toggle = (id: string) => setChosen((c) => {
    const next = new Set(c[kind])
    if (next.has(id)) next.delete(id)
    else next.add(id)
    return { ...c, [kind]: next }
  })
  const copy = async () => {
    setBusy(true)
    setError(null)
    try {
      const r = await api.useFromLibrary(projectId, { objectIds: [...chosen.objects], fieldIds: [...chosen.fields], errorCodeIds: [...chosen.codes] })
      setResult(r)
      await refresh(projectId)
    } catch (e) {
      setError(e)
    } finally {
      setBusy(false)
    }
  }

  return (
    <Dialog open onClose={onClose} maxWidth="md" fullWidth aria-labelledby="library-picker-title">
      <DialogTitle id="library-picker-title">Add from the shared library</DialogTitle>
      <DialogContent sx={{ minHeight: 420 }}>
        {result ? (
          <Alert severity="success" sx={{ mt: 1 }}>
            <b>Copied into {projectName}.</b>
            {result.created.length > 0 && <Box>New: {result.created.join(', ')}</Box>}
            {result.reused.length > 0 && <Box>Already in the project (linked, not copied again): {result.reused.join(', ')}</Box>}
            {result.renamed.length > 0 && <Box>Copied under another name: {result.renamed.join('; ')}</Box>}
          </Alert>
        ) : (
          <>
            <Typography variant="body2" color="text.secondary" sx={{ mb: 1 }}>
              Choose what to copy into <b>{projectName}</b>. An object brings the objects it holds and the error codes its fields use.
              The copies are the project's own: change them freely.
            </Typography>
            <ErrorSummary error={error} />
            <Tabs value={kind} onChange={(_, k) => setKind(k)} aria-label="Library item kind">
              {KINDS.map((k) => <Tab key={k.id} value={k.id} label={`${k.label}${chosen[k.id].size ? ` (${chosen[k.id].size})` : ''}`} />)}
            </Tabs>
            <TextField size="small" fullWidth placeholder="Find in the library" value={query} onChange={(e) => setQuery(e.target.value)} sx={{ my: 1.5 }}
              slotProps={{ htmlInput: { 'aria-label': 'Find in the library' }, input: { startAdornment: <InputAdornment position="start"><SearchIcon fontSize="small" /></InputAdornment> } }} />
            {!library.data ? <CircularProgress /> : (
              <List dense aria-label="Library items" sx={{ maxHeight: 320, overflow: 'auto', border: 1, borderColor: 'divider', borderRadius: 1 }}>
                {items.length === 0 && <Typography variant="body2" color="text.secondary" sx={{ p: 2 }}>{query ? 'Nothing matches.' : 'The library has none yet.'}</Typography>}
                {items.map((i) => {
                  const there = linked.has(i.id)
                  return (
                    <ListItemButton key={i.id} onClick={() => toggle(i.id)} dense>
                      <ListItemIcon sx={{ minWidth: 36 }}>
                        <Checkbox edge="start" size="small" checked={chosen[kind].has(i.id)} tabIndex={-1} slotProps={{ input: { 'aria-label': `Choose ${i.name}` } }} />
                      </ListItemIcon>
                      <ListItemText primary={i.name} secondary={i.detail} slotProps={{ primary: { sx: { fontWeight: 500 } }, secondary: { noWrap: true } }} />
                      {there && <Chip size="small" label="in this project" sx={{ ml: 1, height: 20, fontSize: 11 }} />}
                    </ListItemButton>
                  )
                })}
              </List>
            )}
          </>
        )}
      </DialogContent>
      <DialogActions>
        <Button onClick={onClose}>{result ? 'Close' : 'Cancel'}</Button>
        {!result && (
          <Button variant="contained" disabled={count === 0 || busy} onClick={copy}>
            {count === 0 ? 'Copy into the project' : `Copy ${count} into the project`}
          </Button>
        )}
      </DialogActions>
    </Dialog>
  )
}
