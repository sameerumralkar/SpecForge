import { useMemo, useState } from 'react'
import {
  Alert, Box, Button, Checkbox, Chip, CircularProgress, Dialog, DialogActions, DialogContent, DialogTitle, IconButton, InputAdornment,
  List, ListItemButton, ListItemIcon, ListItemText, Snackbar, Tab, Tabs, TextField, Tooltip, Typography,
} from '@mui/material'
import LocalLibraryOutlinedIcon from '@mui/icons-material/LocalLibraryOutlined'
import LibraryAddOutlinedIcon from '@mui/icons-material/LibraryAddOutlined'
import SearchIcon from '@mui/icons-material/Search'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { ApiError, api } from '../../api/client'
import { registry, registryKeys, VERSION_STATUS_LABEL, type Summary } from '../../api/registry'
import { useErrorCodes, useFieldDefinitions, useLibrary, usePayloads, useProject } from '../../api/hooks'
import type { CopyResult, LibrarySelection } from '../../api/types'
import { ErrorSummary } from '../ErrorSummary'
import { fieldSummary } from '../../lib/inventory'

export type LibraryKind = 'objects' | 'fields' | 'codes'
type PickerTab = LibraryKind | 'canonicalObjects' | 'canonicalFields'

const KINDS: { id: PickerTab; label: string }[] = [
  { id: 'objects', label: 'Objects' }, { id: 'fields', label: 'Fields' }, { id: 'codes', label: 'Error codes' },
  { id: 'canonicalObjects', label: 'Canonical objects' }, { id: 'canonicalFields', label: 'Canonical fields' },
]

/** What a copy did, library and canonical together; {@code problems}: what couldn't be copied, and why. */
interface PickResult extends CopyResult { problems: string[] }

function messageOf(e: unknown): string {
  if (e instanceof ApiError && e.errors.length) return e.errors.map((x) => x.message).join('; ')
  return e instanceof Error ? e.message : String(e)
}

/** "Approved v2 · v3 waiting for approval", or why it can't be used yet. */
function canonicalStatus(s: Summary): string {
  const parts = [s.currentVersion ? `Approved v${s.currentVersion}` : 'No approved version yet: can\'t be added']
  if (s.openVersion && s.openStatus) parts.push(`v${s.openVersion} ${VERSION_STATUS_LABEL[s.openStatus].toLowerCase()}`)
  return parts.join(' · ')
}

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
      <Tooltip describeChild title="Copy fields, objects and error codes, or approved canonical definitions, from the shared library into this project">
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
  const canonicalObjects = useQuery({ queryKey: registryKeys.list('OBJECT', {}), queryFn: () => registry.list('OBJECT', {}) })
  const canonicalFields = useQuery({ queryKey: registryKeys.list('FIELD', {}), queryFn: () => registry.list('FIELD', {}) })
  const canonicalRefs = useQuery({ queryKey: registryKeys.references(projectId), queryFn: () => registry.references(projectId) })
  const client = useQueryClient()
  const refresh = useRefreshLibrary()
  const [kind, setKind] = useState<PickerTab>(initial)
  const [query, setQuery] = useState('')
  const [chosen, setChosen] = useState<Record<PickerTab, Set<string>>>({
    objects: new Set(), fields: new Set(), codes: new Set(), canonicalObjects: new Set(), canonicalFields: new Set(),
  })
  const [result, setResult] = useState<PickResult | null>(null)
  const [error, setError] = useState<unknown>(null)
  const [busy, setBusy] = useState(false)

  const linked = useMemo(() => new Set([
    ...[...(ownObjects.data ?? []), ...(ownFields.data ?? []), ...(ownCodes.data ?? [])].map((x) => x.libraryId),
    ...(canonicalRefs.data ?? []).map((r) => r.canonicalObjectId),
    ...(ownFields.data ?? []).map((d) => d.canonical?.fieldId),
  ].filter(Boolean) as string[]), [ownObjects.data, ownFields.data, ownCodes.data, canonicalRefs.data])

  const items = useMemo(() => {
    const q = query.trim().toLowerCase()
    const canonical = (list: Summary[] | undefined) => (list ?? []).map((c) => ({
      id: c.id, name: c.name, disabled: !c.currentVersion,
      detail: `${canonicalStatus(c)}${c.domainName ? ` · ${c.domainName}` : ''}${c.description ? ` · ${c.description}` : ''}`,
    }))
    const all: { id: string; name: string; detail: string; disabled?: boolean }[] = kind === 'canonicalObjects' ? canonical(canonicalObjects.data)
      : kind === 'canonicalFields' ? canonical(canonicalFields.data)
      : kind === 'objects'
      ? (libObjects.data ?? []).map((p) => ({ id: p.id, name: p.name, detail: `${p.fields.length} field${p.fields.length === 1 ? '' : 's'}: ${p.fields.map((f) => f.name).join(', ')}` }))
      : kind === 'fields'
        ? (libFields.data ?? []).map((d) => ({ id: d.id, name: d.field.name, detail: fieldSummary(d.field) }))
        : (libCodes.data ?? []).map((c) => ({ id: c.id, name: c.code, detail: `${c.status} · ${c.message}` }))
    return all.filter((i) => !q || `${i.name} ${i.detail}`.toLowerCase().includes(q))
  }, [kind, query, libObjects.data, libFields.data, libCodes.data, canonicalObjects.data, canonicalFields.data])

  const count = Object.values(chosen).reduce((n, set) => n + set.size, 0)
  const toggle = (id: string) => setChosen((c) => {
    const next = new Set(c[kind])
    if (next.has(id)) next.delete(id)
    else next.add(id)
    return { ...c, [kind]: next }
  })
  const copy = async () => {
    setBusy(true)
    setError(null)
    const out: PickResult = { created: [], reused: [], renamed: [], problems: [] }
    try {
      if (chosen.objects.size + chosen.fields.size + chosen.codes.size > 0) {
        const r = await api.useFromLibrary(projectId, { objectIds: [...chosen.objects], fieldIds: [...chosen.fields], errorCodeIds: [...chosen.codes] })
        out.created.push(...r.created)
        out.reused.push(...r.reused)
        out.renamed.push(...r.renamed)
      }
    } catch (e) {
      // Nothing was copied yet: show the error and let the person change the choice.
      setError(e)
      setBusy(false)
      return
    }
    // Each canonical object is its own copy (with the objects it needs); one that can't be copied doesn't stop the rest.
    for (const id of chosen.canonicalObjects) {
      const name = canonicalObjects.data?.find((c) => c.id === id)?.name ?? id
      try {
        const r = await registry.use(projectId, id)
        out.created.push(...r.created)
        out.reused.push(...r.kept)
      } catch (e) {
        out.problems.push(`${name}: ${messageOf(e)}`)
      }
    }
    if (chosen.canonicalFields.size > 0) {
      try {
        const r = await registry.useFields(projectId, [...chosen.canonicalFields])
        out.created.push(...r.created)
        out.reused.push(...r.kept)
      } catch (e) {
        out.problems.push(`Canonical fields (none copied): ${messageOf(e)}`)
      }
    }
    setResult(out)
    await refresh(projectId)
    await client.invalidateQueries({ queryKey: ['canonical'] })
    setBusy(false)
  }

  return (
    <Dialog open onClose={onClose} maxWidth="md" fullWidth aria-labelledby="library-picker-title">
      <DialogTitle id="library-picker-title">Add from the shared library</DialogTitle>
      <DialogContent sx={{ minHeight: 420 }}>
        {result ? (
          <>
            {(result.created.length + result.reused.length + result.renamed.length > 0 || result.problems.length === 0) && (
              <Alert severity="success" sx={{ mt: 1 }}>
                <b>Copied into {projectName}.</b>
                {result.created.length > 0 && <Box>New: {result.created.join(', ')}</Box>}
                {result.reused.length > 0 && <Box>Already in the project (linked, not copied again): {result.reused.join(', ')}</Box>}
                {result.renamed.length > 0 && <Box>Copied under another name: {result.renamed.join('; ')}</Box>}
              </Alert>
            )}
            {result.problems.length > 0 && (
              <Alert severity="warning" sx={{ mt: 1 }}>
                <b>Not copied:</b>
                <Box component="ul" sx={{ m: 0, pl: 2.5 }}>{result.problems.map((p) => <li key={p}>{p}</li>)}</Box>
              </Alert>
            )}
          </>
        ) : (
          <>
            <Typography variant="body2" color="text.secondary" sx={{ mb: 1 }}>
              Choose what to copy into <b>{projectName}</b>. An object brings the objects it holds and the error codes its fields use.
              The copies are the project's own: change them freely. Canonical definitions are copied at their approved version and stay
              linked to it, so the project can later move to a newer approved version.
            </Typography>
            <ErrorSummary error={error} />
            <Tabs value={kind} onChange={(_, k) => setKind(k)} aria-label="Library item kind" variant="scrollable" scrollButtons="auto">
              {KINDS.map((k) => <Tab key={k.id} value={k.id} label={`${k.label}${chosen[k.id].size ? ` (${chosen[k.id].size})` : ''}`} />)}
            </Tabs>
            <TextField size="small" fullWidth placeholder="Find in the library" value={query} onChange={(e) => setQuery(e.target.value)} sx={{ my: 1.5 }}
              slotProps={{ htmlInput: { 'aria-label': 'Find in the library' }, input: { startAdornment: <InputAdornment position="start"><SearchIcon fontSize="small" /></InputAdornment> } }} />
            {!library.data ? <CircularProgress /> : (
              <List dense aria-label="Library items" sx={{ maxHeight: 320, overflow: 'auto', border: 1, borderColor: 'divider', borderRadius: 1 }}>
                {items.length === 0 && <Typography variant="body2" color="text.secondary" sx={{ p: 2 }}>{query ? 'Nothing matches.' : kind.startsWith('canonical') ? 'The registry has none yet.' : 'The library has none yet.'}</Typography>}
                {items.map((i) => {
                  const there = linked.has(i.id)
                  return (
                    <ListItemButton key={i.id} onClick={() => toggle(i.id)} dense disabled={i.disabled}>
                      <ListItemIcon sx={{ minWidth: 36 }}>
                        <Checkbox edge="start" size="small" checked={chosen[kind].has(i.id)} tabIndex={-1} disabled={i.disabled}
                          slotProps={{ input: { 'aria-label': `Choose ${i.name}` } }} />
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
