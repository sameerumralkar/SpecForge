import { useState } from 'react'
import { Link as RouterLink, useNavigate, useParams } from 'react-router'
import { useQuery } from '@tanstack/react-query'
import {
  Alert, Box, Chip, Link, Paper, Stack, Tab, Table, TableBody, TableCell, TableHead, TableRow, Tabs, TextField, Typography,
} from '@mui/material'
import { ACTIVE, intel, intelKeys, type ArtifactView, type ChangeView, type Scan } from '../../api/intel'
import { ErrorSummary } from '../../components/ErrorSummary'
import { IntelHeader } from './IntelLayout'
import { mono, shortCommit, StatusChip, TechnologyChips, when } from './parts'

const fmt = (added: number, changed: number, removed: number) => `+${added} ~${changed} −${removed}`

function duration(s: Scan) {
  if (!s.startedAt) return '—'
  const ms = new Date(s.finishedAt ?? Date.now()).getTime() - new Date(s.startedAt).getTime()
  return ms < 1000 ? `${ms} ms` : ms < 120_000 ? `${(ms / 1000).toFixed(1)} s` : `${Math.round(ms / 60000)} min`
}

/** Every scan, newest first; a scan shows what it read, changed and could not read. */
export function ScansPage() {
  const { scanId } = useParams()
  const navigate = useNavigate()
  const scans = useQuery({
    queryKey: intelKeys.scans(), queryFn: () => intel.scans(),
    refetchInterval: (q) => (q.state.data?.some((s) => ACTIVE.includes(s.status)) ? 2000 : false),
  })
  if (scanId) return <ScanDetail scanId={scanId} />
  return (
    <>
      <IntelHeader title="Scan history" subtitle="Every scan of every repository: what it read, found, changed, and could not read." />
      <Box sx={{ p: 3 }}>
        <ErrorSummary error={scans.error} />
        {scans.data?.length === 0 && <Alert severity="info">No scans yet.</Alert>}
        {!!scans.data?.length && <ScanTable scans={scans.data} onOpen={(id) => navigate(`/intel/scans/${id}`)} />}
      </Box>
    </>
  )
}

export function ScanTable({ scans, onOpen }: { scans: Scan[]; onOpen: (id: string) => void }) {
  return (
    <Paper variant="outlined" sx={{ overflowX: 'auto' }}>
      <Table size="small" aria-label="Scans">
        <TableHead>
          <TableRow>
            <TableCell>When</TableCell>
            <TableCell>Repository</TableCell>
            <TableCell>Scan</TableCell>
            <TableCell>Status</TableCell>
            <TableCell>Commit</TableCell>
            <TableCell align="right">Files</TableCell>
            <TableCell>Objects</TableCell>
            <TableCell>Fields</TableCell>
            <TableCell>Took</TableCell>
          </TableRow>
        </TableHead>
        <TableBody>
          {scans.map((s) => (
            <TableRow key={s.id} hover onClick={() => onOpen(s.id)} sx={{ cursor: 'pointer' }}>
              <TableCell>{when(s.requestedAt)}</TableCell>
              <TableCell>{s.repositoryName}</TableCell>
              <TableCell>{s.type === 'FULL' ? 'Full' : 'Incremental'}{s.requestedBy ? ` · ${s.requestedBy}` : ''}</TableCell>
              <TableCell><StatusChip status={s.status} /></TableCell>
              <TableCell sx={mono}>{shortCommit(s.commitId) ?? '—'}</TableCell>
              <TableCell align="right">{s.filesTotal}</TableCell>
              <TableCell sx={mono}>{fmt(s.objectsAdded, s.objectsChanged, s.objectsRemoved)}</TableCell>
              <TableCell sx={mono}>{fmt(s.fieldsAdded, s.fieldsChanged, s.fieldsRemoved)}</TableCell>
              <TableCell>{duration(s)}</TableCell>
            </TableRow>
          ))}
        </TableBody>
      </Table>
    </Paper>
  )
}

function ScanDetail({ scanId }: { scanId: string }) {
  const scan = useQuery({
    queryKey: intelKeys.scan(scanId), queryFn: () => intel.scanDetail(scanId),
    refetchInterval: (q) => (q.state.data && ACTIVE.includes(q.state.data.status) ? 2000 : false),
  })
  const changes = useQuery({ queryKey: ['intel', 'scan-changes', scanId], queryFn: () => intel.scanChanges(scanId),
    enabled: !!scan.data && !ACTIVE.includes(scan.data.status) })
  const s = scan.data
  return (
    <>
      <IntelHeader title={s ? `Scan of ${s.repositoryName}` : 'Scan'} subtitle={s ? `${s.type === 'FULL' ? 'Full' : 'Incremental'} scan requested ${when(s.requestedAt)}${s.requestedBy ? ` by ${s.requestedBy}` : ''}` : undefined}
        actions={<Link component={RouterLink} to="/intel/scans">All scans</Link>} />
      <Box sx={{ p: 3 }}>
        <ErrorSummary error={scan.error} />
        {s && (
          <Stack spacing={3}>
            <Stack direction="row" spacing={3} sx={{ flexWrap: 'wrap', rowGap: 1, alignItems: 'center' }}>
              <StatusChip status={s.status} />
              <Typography variant="body2">{s.progressMessage}</Typography>
              <Typography variant="body2" sx={mono}>
                {s.branch ? `${s.branch} ` : ''}{s.previousCommitId && s.previousCommitId !== s.commitId ? `${shortCommit(s.previousCommitId)} → ` : ''}{shortCommit(s.commitId) ?? ''}
              </Typography>
              <Typography variant="body2">Took {duration(s)}</Typography>
            </Stack>
            <Stack direction="row" spacing={2} sx={{ flexWrap: 'wrap', rowGap: 2 }}>
              <Figure label="Files" value={s.filesTotal} detail={`${s.filesScanned} read · ${s.filesUnchanged} unchanged · ${s.filesUnsupported} unsupported · ${s.filesFailed} failed`} />
              <Figure label="Objects" value={s.objectsFound} detail={fmt(s.objectsAdded, s.objectsChanged, s.objectsRemoved)} />
              <Figure label="Fields" value={s.fieldsFound} detail={fmt(s.fieldsAdded, s.fieldsChanged, s.fieldsRemoved)} />
            </Stack>
            <Box>
              <Typography variant="subtitle2" gutterBottom>Technologies</Typography>
              <TechnologyChips technologies={s.technologies} />
            </Box>
            <Unsupported scan={s} />
            {s.errors.length > 0 && (
              <Alert severity="error">
                <b>{s.errors.length} file{s.errors.length === 1 ? '' : 's'} could not be read</b> (what was found in them before is kept):
                <Box component="ul" sx={{ m: 0, pl: 2.5 }}>
                  {s.errors.slice(0, 50).map((e, i) => <li key={i}><code>{e.path}</code>: {e.message}</li>)}
                </Box>
              </Alert>
            )}
            {changes.data && <Changes changes={changes.data} />}
          </Stack>
        )}
      </Box>
    </>
  )
}

function Figure({ label, value, detail }: { label: string; value: number; detail: string }) {
  return (
    <Paper variant="outlined" sx={{ p: 2, minWidth: 220 }}>
      <Typography variant="overline" color="text.secondary">{label}</Typography>
      <Typography variant="h5">{value}</Typography>
      <Typography variant="caption" color="text.secondary" sx={mono}>{detail}</Typography>
    </Paper>
  )
}

/** Technologies and constructs not extracted: always shown, so nothing passes for read that wasn't. */
function Unsupported({ scan }: { scan: Scan }) {
  const techs = scan.unsupported.technologies ?? []
  const constructs = scan.unsupported.constructs ?? []
  if (!techs.length && !constructs.length) return <Alert severity="success">Everything this scan found was read: no unsupported technologies or constructs.</Alert>
  return (
    <Alert severity="warning">
      <Typography variant="subtitle2">Not extracted</Typography>
      {techs.length > 0 && (
        <Box component="ul" sx={{ m: 0, pl: 2.5 }}>
          {techs.map((t) => <li key={t.technology}><b>{t.label}</b>: {t.files} file{t.files === 1 ? '' : 's'}. {t.reason}.</li>)}
        </Box>
      )}
      {constructs.length > 0 && (
        <>
          <Typography variant="body2" sx={{ mt: 1 }}>Constructs read files use that are kept as written but not turned into fields:</Typography>
          <Box component="ul" sx={{ m: 0, pl: 2.5 }}>
            {constructs.map((c) => <li key={c.construct}><b>{c.construct}</b> ({c.count}): <span style={{ fontSize: 12 }}>{c.example}</span></li>)}
          </Box>
        </>
      )}
    </Alert>
  )
}

const CHANGE_COLOR = { ADDED: 'success', CHANGED: 'warning', REMOVED: 'error' } as const

export function Changes({ changes, title = 'What changed' }: { changes: ChangeView[]; title?: string }) {
  const [filter, setFilter] = useState('')
  const shown = changes.filter((c) => !filter || c.summary.toLowerCase().includes(filter.toLowerCase()))
  return (
    <Box>
      <Stack direction="row" spacing={2} sx={{ alignItems: 'center', mb: 1 }}>
        <Typography variant="subtitle2">{title} ({changes.length})</Typography>
        {changes.length > 10 && <TextField size="small" label="Filter" value={filter} onChange={(e) => setFilter(e.target.value)} />}
      </Stack>
      {changes.length === 0 ? <Typography variant="body2" color="text.secondary">No changes.</Typography> : (
        <Paper variant="outlined">
          <Table size="small" aria-label={title}>
            <TableBody>
              {shown.slice(0, 500).map((c) => (
                <TableRow key={c.id}>
                  <TableCell sx={{ width: 110 }}><Chip size="small" label={c.changeType.toLowerCase()} color={CHANGE_COLOR[c.changeType]} variant="outlined" /></TableCell>
                  <TableCell sx={{ width: 110 }}>{c.subjectType.toLowerCase()}</TableCell>
                  <TableCell>{c.summary}</TableCell>
                  <TableCell sx={{ ...mono, width: 110 }}>{shortCommit(c.commitId) ?? ''}</TableCell>
                  <TableCell sx={{ width: 180 }}>{when(c.at)}</TableCell>
                </TableRow>
              ))}
            </TableBody>
          </Table>
        </Paper>
      )}
    </Box>
  )
}

/** One repository: its files (and how each was read) and its scans. */
export function RepositoryDetailPage() {
  const { repositoryId } = useParams()
  const navigate = useNavigate()
  const [tab, setTab] = useState<'files' | 'scans'>('files')
  const [status, setStatus] = useState('')
  const repo = useQuery({ queryKey: intelKeys.repository(repositoryId!), queryFn: () => intel.repository(repositoryId!) })
  const files = useQuery({ queryKey: intelKeys.files(repositoryId!), queryFn: () => intel.files(repositoryId!) })
  const scans = useQuery({ queryKey: intelKeys.scans(repositoryId), queryFn: () => intel.scans(repositoryId) })
  const r = repo.data
  const shown = (files.data ?? []).filter((f) => !f.removed && (!status || f.status === status))
  return (
    <>
      <IntelHeader title={r?.name ?? 'Repository'} subtitle={r ? `${r.type === 'GIT' ? 'Git' : 'Folder'}: ${r.location}${r.branch ? ` (${r.branch})` : ''}` : undefined}
        actions={<Link component={RouterLink} to="/intel/repositories">All repositories</Link>} />
      <Box sx={{ p: 3 }}>
        <ErrorSummary error={repo.error ?? files.error} />
        {r && (
          <Stack spacing={2}>
            <Stack direction="row" spacing={3} sx={{ alignItems: 'center', flexWrap: 'wrap', rowGap: 1 }}>
              <StatusChip status={r.scanStatus} />
              <Typography variant="body2">Last scanned {when(r.lastScanDate)}{r.lastCommitId ? ` at ${shortCommit(r.lastCommitId)}` : ''}</Typography>
              <Link component={RouterLink} to={`/intel/objects?repositoryId=${r.id}`}>{r.objects} objects</Link>
              <Link component={RouterLink} to={`/intel/fields?repositoryId=${r.id}`}>{r.fields} fields</Link>
            </Stack>
            <TechnologyChips technologies={r.detectedTechnologies} />
            <Tabs value={tab} onChange={(_, t) => setTab(t)}>
              <Tab value="files" label={`Files (${files.data?.filter((f) => !f.removed).length ?? 0})`} />
              <Tab value="scans" label={`Scans (${scans.data?.length ?? 0})`} />
            </Tabs>
            {tab === 'files' && (
              <>
                <TextField select size="small" label="Status" value={status} onChange={(e) => setStatus(e.target.value)} sx={{ width: 220 }}
                  slotProps={{ select: { native: true }, inputLabel: { shrink: true } }}>
                  <option value="">All</option>
                  <option value="EXTRACTED">Read</option>
                  <option value="UNSUPPORTED">Unsupported</option>
                  <option value="DETECTED">Nothing to extract</option>
                  <option value="FAILED">Could not be read</option>
                </TextField>
                <FileTable files={shown} />
              </>
            )}
            {tab === 'scans' && scans.data && <ScanTable scans={scans.data} onOpen={(id) => navigate(`/intel/scans/${id}`)} />}
          </Stack>
        )}
      </Box>
    </>
  )
}

const FILE_STATUS: Record<ArtifactView['status'], { label: string; color: 'success' | 'warning' | 'default' | 'error' }> = {
  EXTRACTED: { label: 'read', color: 'success' }, UNSUPPORTED: { label: 'unsupported', color: 'warning' },
  DETECTED: { label: 'nothing to extract', color: 'default' }, FAILED: { label: 'could not be read', color: 'error' },
}

function FileTable({ files }: { files: ArtifactView[] }) {
  return (
    <Paper variant="outlined" sx={{ overflowX: 'auto' }}>
      <Table size="small" aria-label="Files">
        <TableHead>
          <TableRow><TableCell>File</TableCell><TableCell>Technologies</TableCell><TableCell>Status</TableCell><TableCell>Notes</TableCell></TableRow>
        </TableHead>
        <TableBody>
          {files.slice(0, 1000).map((f) => (
            <TableRow key={f.id}>
              <TableCell sx={mono}>{f.path}</TableCell>
              <TableCell>{(f.technologies ?? '').split(',').filter(Boolean).map((t) => t.toLowerCase().replace('_', ' ')).join(', ')}</TableCell>
              <TableCell><Chip size="small" label={FILE_STATUS[f.status].label} color={FILE_STATUS[f.status].color} variant="outlined" /></TableCell>
              <TableCell><Typography variant="caption" color="text.secondary">{f.message}</Typography></TableCell>
            </TableRow>
          ))}
        </TableBody>
      </Table>
    </Paper>
  )
}
