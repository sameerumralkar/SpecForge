import { useEffect, useState } from 'react'
import { Link as RouterLink } from 'react-router'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import {
  Accordion, AccordionDetails, AccordionSummary, Alert, Box, Button, Chip, Dialog, DialogActions, DialogContent, DialogTitle, IconButton,
  LinearProgress, Link, MenuItem, Paper, Stack, Table, TableBody, TableCell, TableHead, TableRow, TextField, ToggleButton,
  ToggleButtonGroup, Tooltip, Typography,
} from '@mui/material'
import AddIcon from '@mui/icons-material/Add'
import EditOutlinedIcon from '@mui/icons-material/EditOutlined'
import DeleteOutlinedIcon from '@mui/icons-material/DeleteOutlined'
import ExpandMoreIcon from '@mui/icons-material/ExpandMore'
import PlayArrowIcon from '@mui/icons-material/PlayArrow'
import CloudUploadOutlinedIcon from '@mui/icons-material/CloudUploadOutlined'
import { ACTIVE, intel, intelKeys, type Repository, type RepositoryRequest, type ScanType } from '../../api/intel'
import { buildZip, selectFolder, type Selection } from '../../lib/zip'
import { errorText } from '../../lib/errors'
import { useAccess } from '../../lib/access'
import { ErrorSummary } from '../../components/ErrorSummary'
import { ConfirmDialog } from '../../components/ConfirmDialog'
import { IntelHeader } from './IntelLayout'
import { mono, shortCommit, StatusChip, TechnologyChips, when } from './parts'

/** Repositories: register folders and Git URLs, scan them (full or incremental), and see what was found. */
export function RepositoriesPage() {
  const access = useAccess()
  const manage = access.can('REPOSITORY_MANAGE')
  const client = useQueryClient()
  const repos = useQuery({
    queryKey: intelKeys.repositories, queryFn: intel.repositories,
    refetchInterval: (q) => (q.state.data?.some((r) => r.activeScan) ? 2000 : false),
  })
  const [editing, setEditing] = useState<Repository | 'new' | null>(null)
  const [scanning, setScanning] = useState<Repository | null>(null)
  const [deleting, setDeleting] = useState<Repository | null>(null)
  const [error, setError] = useState<unknown>(null)

  const refresh = () => client.invalidateQueries({ queryKey: intelKeys.all })
  const cancel = async (scanId: string) => {
    try {
      await intel.cancelScan(scanId)
      await refresh()
    } catch (e) {
      setError(e)
    }
  }
  const remove = async () => {
    if (!deleting) return
    try {
      await intel.deleteRepository(deleting.id)
      setError(null)
      await refresh()
    } catch (e) {
      setError(e)
    }
    setDeleting(null)
  }

  return (
    <>
      <IntelHeader title="Repositories"
        subtitle="Git repositories, folders on the server, and folders uploaded from your computer, whose objects and fields SpecForge reads. Scans run in the background; nothing in a repository is run."
        actions={manage && <Button variant="contained" startIcon={<AddIcon />} onClick={() => setEditing('new')}>Add repository</Button>} />
      <Box sx={{ p: 3 }}>
        <ErrorSummary error={error ?? repos.error} />
        <Capabilities />
        {repos.data && repos.data.length === 0 && (
          <Alert severity="info" sx={{ mt: 2 }}>
            No repositories yet.{manage ? ' Add a Git URL, a folder on the server, or upload a folder from your computer.' : ' Ask an administrator to add one.'} The SpecForge source has test
            repositories in <code>examples/repositories</code>.
          </Alert>
        )}
        {repos.data && repos.data.length > 0 && (
          <Paper variant="outlined" sx={{ mt: 2, overflowX: 'auto' }}>
            <Table size="small" aria-label="Repositories">
              <TableHead>
                <TableRow>
                  <TableCell>Repository</TableCell>
                  <TableCell>Technologies</TableCell>
                  <TableCell align="right">Objects</TableCell>
                  <TableCell align="right">Fields</TableCell>
                  <TableCell>Last scan</TableCell>
                  <TableCell align="right" sx={{ width: 150 }} />
                </TableRow>
              </TableHead>
              <TableBody>
                {repos.data.map((r) => (
                  <TableRow key={r.id} hover sx={{ verticalAlign: 'top' }}>
                    <TableCell sx={{ maxWidth: 360 }}>
                      <Link component={RouterLink} to={`/intel/repositories/${r.id}`} sx={{ fontWeight: 600 }}>{r.name}</Link>
                      <Typography variant="caption" component="div" color="text.secondary" sx={{ ...mono, wordBreak: 'break-all' }}>
                        {r.type === 'GIT' ? 'Git' : r.type === 'UPLOAD' ? 'Uploaded' : 'Folder'}: {r.location}{r.branch ? ` (${r.branch})` : ''}
                        {r.type === 'UPLOAD' && !r.uploaded && ' (nothing uploaded yet)'}
                      </Typography>
                      {r.businessDomain && <Chip size="small" label={r.businessDomain} sx={{ mt: 0.5 }} />}
                    </TableCell>
                    <TableCell sx={{ maxWidth: 320 }}><TechnologyChips technologies={r.detectedTechnologies} /></TableCell>
                    <TableCell align="right">
                      <Link component={RouterLink} to={`/intel/objects?repositoryId=${r.id}`}>{r.objects}</Link>
                    </TableCell>
                    <TableCell align="right">
                      <Link component={RouterLink} to={`/intel/fields?repositoryId=${r.id}`}>{r.fields}</Link>
                    </TableCell>
                    <TableCell sx={{ minWidth: 220 }}>
                      {r.activeScan ? (
                        <Box>
                          <Stack direction="row" spacing={1} sx={{ alignItems: 'center' }}>
                            <StatusChip status={r.activeScan.status} />
                            {manage && !r.activeScan.cancelRequested && (
                              <Button size="small" onClick={() => void cancel(r.activeScan!.id)}>Cancel</Button>
                            )}
                          </Stack>
                          <LinearProgress sx={{ mt: 1 }} variant={r.activeScan.filesTotal ? 'determinate' : 'indeterminate'}
                            value={r.activeScan.filesTotal ? (100 * r.activeScan.filesScanned) / r.activeScan.filesTotal : undefined} />
                          <Typography variant="caption" color="text.secondary">{r.activeScan.progressMessage}</Typography>
                        </Box>
                      ) : (
                        <Box>
                          <StatusChip status={r.scanStatus} />
                          <Typography variant="caption" component="div" color="text.secondary">
                            {when(r.lastScanDate)}{r.lastCommitId ? ` · ${shortCommit(r.lastCommitId)}` : ''}
                          </Typography>
                        </Box>
                      )}
                    </TableCell>
                    <TableCell align="right" sx={{ whiteSpace: 'nowrap' }}>
                      {manage && (
                        <>
                          <Tooltip title="Scan"><span>
                            <IconButton aria-label={`Scan ${r.name}`} disabled={!!r.activeScan} onClick={() => setScanning(r)}><PlayArrowIcon /></IconButton>
                          </span></Tooltip>
                          {r.type === 'UPLOAD' && (
                            <Tooltip title="Upload new files, then scan"><span>
                              <IconButton aria-label={`Upload new files for ${r.name}`} disabled={!!r.activeScan} onClick={() => setEditing(r)}>
                                <CloudUploadOutlinedIcon fontSize="small" />
                              </IconButton>
                            </span></Tooltip>
                          )}
                          <Tooltip title="Change"><IconButton aria-label={`Change ${r.name}`} onClick={() => setEditing(r)}><EditOutlinedIcon fontSize="small" /></IconButton></Tooltip>
                          <Tooltip title="Remove"><span>
                            <IconButton aria-label={`Remove ${r.name}`} disabled={!!r.activeScan} onClick={() => setDeleting(r)}><DeleteOutlinedIcon fontSize="small" /></IconButton>
                          </span></Tooltip>
                        </>
                      )}
                    </TableCell>
                  </TableRow>
                ))}
              </TableBody>
            </Table>
          </Paper>
        )}
      </Box>
      {editing && <RepositoryDialog repository={editing === 'new' ? null : editing} onClose={() => setEditing(null)} onSaved={refresh} />}
      {scanning && <ScanDialog repository={scanning} onClose={() => setScanning(null)} onStarted={refresh} />}
      <ConfirmDialog open={!!deleting} title={`Remove ${deleting?.name}?`} confirmLabel="Remove" onConfirm={remove} onClose={() => setDeleting(null)}>
        Its scans and everything discovered in it are removed from SpecForge. The repository itself is not touched.
      </ConfirmDialog>
    </>
  )
}

/** What SpecForge reads, and what it only detects: never claims more than it extracts. */
function Capabilities() {
  const caps = useQuery({ queryKey: intelKeys.capabilities, queryFn: intel.capabilities, staleTime: Infinity })
  if (!caps.data) return null
  const read = caps.data.filter((c) => c.extracted)
  const detected = caps.data.filter((c) => !c.extracted)
  return (
    <Accordion variant="outlined" disableGutters>
      <AccordionSummary expandIcon={<ExpandMoreIcon />}>
        <Typography variant="body2">
          <b>Reads</b> {read.map((c) => c.label).join(', ')}. <b>Detects only</b> {detected.length} other technologies (reported as unsupported).
        </Typography>
      </AccordionSummary>
      <AccordionDetails>
        <Table size="small" aria-label="Supported technologies">
          <TableBody>
            {caps.data.map((c) => (
              <TableRow key={c.technology}>
                <TableCell sx={{ width: 200 }}>{c.label}</TableCell>
                <TableCell sx={{ width: 140 }}>
                  <Chip size="small" label={c.extracted ? 'extracted' : 'detected only'} color={c.extracted ? 'primary' : 'default'}
                    variant={c.extracted ? 'filled' : 'outlined'} />
                </TableCell>
                <TableCell>
                  <Typography variant="body2" color="text.secondary">
                    {c.extracted ? c.extracts.join('; ') : 'Files are found and counted, and listed as unsupported. Nothing is extracted from them yet.'}
                  </Typography>
                </TableCell>
              </TableRow>
            ))}
          </TableBody>
        </Table>
      </AccordionDetails>
    </Accordion>
  )
}

function RepositoryDialog({ repository, onClose, onSaved }: { repository: Repository | null; onClose: () => void; onSaved: () => void }) {
  const credentials = useQuery({ queryKey: ['intel', 'credentials'], queryFn: intel.credentials })
  const [form, setForm] = useState<RepositoryRequest>(() => repository
    ? { name: repository.name, type: repository.type, location: repository.location, branch: repository.branch ?? '',
      credentialRef: repository.credentialRef ?? '', businessDomain: repository.businessDomain ?? '', description: repository.description ?? '',
      includePaths: repository.includePaths ?? '', excludePaths: repository.excludePaths ?? '' }
    : { name: '', type: 'GIT', location: '', branch: '', credentialRef: '', businessDomain: '', description: '', includePaths: '', excludePaths: '' })
  const [error, setError] = useState<unknown>(null)
  const [saving, setSaving] = useState(false)
  // An upload: a chosen folder (packed here) or a .zip (sent as it is).
  const [picked, setPicked] = useState<Selection | null>(null)
  const [zipFile, setZipFile] = useState<File | null>(null)
  const [progress, setProgress] = useState<string | null>(null)
  // A repository added before its upload failed: trying again uploads to it rather than adding another.
  const [createdId, setCreatedId] = useState<string | null>(null)
  const set = (patch: Partial<RepositoryRequest>) => setForm({ ...form, ...patch })
  const err = (f: string) => errorText(error, f)
  const choose = (label: string, patch: { picked?: Selection | null; zip?: File | null }) => {
    setPicked(patch.picked ?? null)
    setZipFile(patch.zip ?? null)
    setForm((f) => ({ ...f, location: label, name: f.name || label.replace(/\.zip$/i, '') }))
  }
  const hasFiles = !!picked || !!zipFile
  const save = async () => {
    setSaving(true)
    setError(null)
    try {
      const body = { ...form, branch: form.type === 'GIT' ? form.branch || null : null, credentialRef: form.type === 'GIT' ? form.credentialRef || null : null }
      let id = repository?.id ?? createdId
      if (id) await intel.updateRepository(id, body)
      else {
        id = (await intel.createRepository(body)).id
        setCreatedId(id)
      }
      if (form.type === 'UPLOAD' && hasFiles) {
        let archive: Blob = zipFile!
        if (picked) {
          archive = await buildZip(picked.files, (done, total) => setProgress(`Packing files: ${done} of ${total}`))
        }
        setProgress(`Uploading ${megabytes(archive.size)}…`)
        await intel.upload(id, archive)
        setProgress('Starting the scan…')
        await intel.scan(id, repository && repository.scanStatus !== 'NEVER' ? 'INCREMENTAL' : 'FULL')
      }
      onSaved()
      onClose()
    } catch (e) {
      setError(e)
      onSaved()
    } finally {
      setSaving(false)
      setProgress(null)
    }
  }
  const types: string[] = repository ? [repository.type] : ['GIT', 'LOCAL', 'UPLOAD']
  return (
    <Dialog open onClose={onClose} maxWidth="sm" fullWidth>
      <DialogTitle>{repository ? `Change ${repository.name}` : 'Add a repository'}</DialogTitle>
      <DialogContent>
        <Stack spacing={2} sx={{ pt: 1 }}>
          <TextField label="Name" value={form.name} onChange={(e) => set({ name: e.target.value })} error={!!err('name')} helperText={err('name')} />
          <ToggleButtonGroup exclusive size="small" value={form.type} onChange={(_, v) => v && set({ type: v, location: '' })} aria-label="Repository type">
            {types.includes('GIT') && <ToggleButton value="GIT">Git URL</ToggleButton>}
            {types.includes('LOCAL') && <ToggleButton value="LOCAL">Folder on the server</ToggleButton>}
            {types.includes('UPLOAD') && <ToggleButton value="UPLOAD">Upload from this computer</ToggleButton>}
          </ToggleButtonGroup>
          {form.type === 'UPLOAD' && (
            <UploadPicker selection={picked} zip={zipFile} existing={repository?.uploaded ?? false} error={err('file') ?? err('location')}
              onFolder={(sel) => choose(sel.folder ?? 'upload', { picked: sel })} onZip={(f) => choose(f.name, { zip: f })} />
          )}
          {form.type !== 'UPLOAD' && <TextField label={form.type === 'GIT' ? 'Git URL' : 'Folder'} value={form.location} onChange={(e) => set({ location: e.target.value })}
            placeholder={form.type === 'GIT' ? 'https://bitbucket.example.com/scm/pay/customer-service.git' : '/srv/repositories/customer-service'}
            slotProps={{ htmlInput: { style: mono } }} error={!!err('location')}
            helperText={err('location') ?? (form.type === 'GIT' ? 'HTTPS. A private repository needs a token: with each scan, or a server secret below'
              : 'A folder on the SpecForge server (allowed folders are set by an administrator)')} />}
          {form.type === 'GIT' && (
            <Stack direction="row" spacing={2}>
              <TextField label="Branch" value={form.branch ?? ''} onChange={(e) => set({ branch: e.target.value })} placeholder="main"
                error={!!err('branch')} helperText={err('branch') ?? 'Empty: the default branch'} sx={{ flex: 1 }} />
              <TextField select label="Server secret" value={form.credentialRef ?? ''} onChange={(e) => set({ credentialRef: e.target.value })}
                error={!!err('credentialRef')} helperText={err('credentialRef') ?? 'A token the server holds; never stored here'} sx={{ flex: 1 }}
                slotProps={{ select: { displayEmpty: true }, inputLabel: { shrink: true } }}>
                <MenuItem value="">None (public, or a token per scan)</MenuItem>
                {(credentials.data ?? []).map((c) => <MenuItem key={c.name} value={c.name}>{c.name}{c.configured ? '' : ' (not set)'}</MenuItem>)}
              </TextField>
            </Stack>
          )}
          <TextField label="Business domain (optional)" value={form.businessDomain ?? ''} onChange={(e) => set({ businessDomain: e.target.value })}
            placeholder="customer" error={!!err('businessDomain')}
            helperText={err('businessDomain') ?? 'Given to every object found; otherwise inferred from package names, and marked as inferred'} />
          <TextField label="Description (optional)" value={form.description ?? ''} onChange={(e) => set({ description: e.target.value })} multiline minRows={2} />
          <Stack direction="row" spacing={2}>
            <TextField label="Only these paths (optional)" value={form.includePaths ?? ''} onChange={(e) => set({ includePaths: e.target.value })}
              placeholder="src/main/**" multiline minRows={2} sx={{ flex: 1 }} slotProps={{ htmlInput: { style: mono } }}
              error={!!err('includePaths')} helperText={err('includePaths') ?? 'Glob patterns, one per line'} />
            <TextField label="Not these paths (optional)" value={form.excludePaths ?? ''} onChange={(e) => set({ excludePaths: e.target.value })}
              placeholder="**/generated/**" multiline minRows={2} sx={{ flex: 1 }} slotProps={{ htmlInput: { style: mono } }}
              error={!!err('excludePaths')} helperText={err('excludePaths') ?? 'Build output, tests and dependencies are skipped anyway'} />
          </Stack>
          {progress && <Box><LinearProgress /><Typography variant="caption" color="text.secondary">{progress}</Typography></Box>}
          <ErrorSummary error={error} />
        </Stack>
      </DialogContent>
      <DialogActions>
        <Button onClick={onClose} disabled={saving}>Cancel</Button>
        <Button variant="contained" disabled={saving || (form.type === 'UPLOAD' && !hasFiles && !repository && !createdId)} onClick={save}>
          {form.type === 'UPLOAD' && hasFiles ? (repository || createdId ? 'Upload and scan' : 'Add, upload and scan') : repository ? 'Save' : 'Add'}
        </Button>
      </DialogActions>
    </Dialog>
  )
}

function megabytes(bytes: number): string {
  return bytes < 1024 * 1024 ? `${Math.max(1, Math.round(bytes / 1024))} KB` : `${(bytes / (1024 * 1024)).toFixed(1)} MB`
}

/**
 * Chooses what to upload: a folder (its files are packed in the browser, without the folders scans never read) or a
 * .zip (sent as it is). Nothing is sent until the dialog is saved.
 */
function UploadPicker({ selection, zip, existing, error, onFolder, onZip }: {
  selection: Selection | null; zip: File | null; existing: boolean; error?: string; onFolder: (s: Selection) => void; onZip: (f: File) => void
}) {
  return (
    <Box>
      <Stack direction="row" spacing={1}>
        <Button variant="outlined" component="label" startIcon={<CloudUploadOutlinedIcon />}>
          Choose a folder…
          <input hidden type="file" multiple aria-label="Folder to upload" ref={(el) => { el?.setAttribute('webkitdirectory', '') }}
            onChange={(e) => { if (e.target.files?.length) onFolder(selectFolder(e.target.files)); e.target.value = '' }} />
        </Button>
        <Button variant="outlined" component="label">
          Choose a .zip…
          <input hidden type="file" accept=".zip,application/zip" aria-label="Zip to upload"
            onChange={(e) => { const f = e.target.files?.[0]; if (f) onZip(f); e.target.value = '' }} />
        </Button>
      </Stack>
      <Typography variant="body2" sx={{ mt: 1 }} color={error ? 'error' : 'text.secondary'} role="status">
        {error ?? (selection
          ? `${selection.folder ?? 'Folder'}: ${selection.files.length} file${selection.files.length === 1 ? '' : 's'}, ${megabytes(selection.bytes)}`
            + (selection.skipped ? ` (${selection.skipped} left out: build output, dependencies, tests, version control)` : '')
          : zip ? `${zip.name}: ${megabytes(zip.size)}`
            : existing ? 'Its files are on the server. Choose a folder or .zip to replace them.'
              : 'The files are copied to the SpecForge server and scanned there. Nothing in them is run, and they aren\'t sent anywhere else.')}
      </Typography>
    </Box>
  )
}

function ScanDialog({ repository, onClose, onStarted }: { repository: Repository; onClose: () => void; onStarted: () => void }) {
  const [type, setType] = useState<ScanType>(repository.scanStatus === 'NEVER' ? 'FULL' : 'INCREMENTAL')
  const [token, setToken] = useState('')
  // The token goes with the signed-in user's name (a Bitbucket Server or Data Center personal token needs its owner's).
  const me = useAccess().user?.username ?? ''
  const [username, setUsername] = useState(me)
  const [error, setError] = useState<unknown>(null)
  useEffect(() => setError(null), [type, token])
  const start = async () => {
    try {
      await intel.scan(repository.id, type, token, username)
      onStarted()
      onClose()
    } catch (e) {
      setError(e)
    }
  }
  return (
    <Dialog open onClose={onClose} maxWidth="xs" fullWidth>
      <DialogTitle>Scan {repository.name}</DialogTitle>
      <DialogContent>
        <Stack spacing={2} sx={{ pt: 1 }}>
          <ToggleButtonGroup exclusive size="small" value={type} onChange={(_, v) => v && setType(v)} aria-label="Scan type">
            <ToggleButton value="INCREMENTAL">Incremental</ToggleButton>
            <ToggleButton value="FULL">Full</ToggleButton>
          </ToggleButtonGroup>
          <Typography variant="body2" color="text.secondary">
            {type === 'FULL' ? 'Reads every file again.' : 'Reads only files whose content changed since the last scan.'} Either way, only real
            changes are recorded, so scanning again is safe.
          </Typography>
          {repository.type === 'GIT' && (
            <TextField label="Token (optional)" type="password" value={token} onChange={(e) => setToken(e.target.value)} autoComplete="off"
              helperText={repository.credentialRef ? `Empty: the server secret ${repository.credentialRef}. Used for this scan only, never stored.`
                : 'For a private repository: an HTTP access token with read access. Used for this scan only, never stored.'} />
          )}
          {repository.type === 'GIT' && token && (
            <TextField label="User name" value={username} onChange={(e) => setUsername(e.target.value)} autoComplete="off"
              placeholder="x-token-auth"
              helperText={(me ? 'Sent with the token: your SpecForge user name, as a Bitbucket Server or Data Center personal token needs. '
                : 'Sent with the token. Empty: x-token-auth. ')
                + 'For a Bitbucket Cloud repository, project or workspace access token, use x-token-auth.'} />
          )}
          <ErrorSummary error={error} />
        </Stack>
      </DialogContent>
      <DialogActions>
        <Button onClick={onClose}>Cancel</Button>
        <Button variant="contained" onClick={start} disabled={repository.activeScan != null || ACTIVE.includes(repository.scanStatus)}>Start scan</Button>
      </DialogActions>
    </Dialog>
  )
}
