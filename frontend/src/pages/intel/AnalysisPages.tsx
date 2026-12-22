import { useEffect, useRef, useState } from 'react'
import { Link as RouterLink, useNavigate, useParams } from 'react-router'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import {
  Alert, Box, Button, Checkbox, Chip, CircularProgress, FormControlLabel, Link, List, ListItemButton, ListItemText, MenuItem, Paper,
  Stack, Switch, Table, TableBody, TableCell, TableHead, TablePagination, TableRow, TextField, Tooltip, Typography,
} from '@mui/material'
import PlayArrowIcon from '@mui/icons-material/PlayArrow'
import ExpandMoreIcon from '@mui/icons-material/ExpandMore'
import ChevronRightIcon from '@mui/icons-material/ChevronRight'
import {
  analysis, analysisKeys, CLASSIFICATION_LABEL, type CandidateFilter, type Classification, type Decision, type DecisionView, type Evidence,
  type FieldSide, type ObjectCandidateDetail, type ObjectCandidateRow, type ObjectSide,
} from '../../api/analysis'
import { intel, intelKeys, type FieldView } from '../../api/intel'
import { useAccess } from '../../lib/access'
import { ErrorSummary } from '../../components/ErrorSummary'
import { IntelHeader } from './IntelLayout'
import { useFilters, useRepositoryOptions } from './InventoryPages'
import { mono, when } from './parts'
import { DraftFieldButton, DraftObjectButton } from './RegistryPages'

const pct = (n: number | null | undefined) => (n === null || n === undefined ? '—' : `${Math.round(n * 100)}%`)

const CONFIDENCE_COLOR: Record<string, 'success' | 'info' | 'default' | 'secondary'> = { HIGH: 'success', MEDIUM: 'info', LOW: 'default', MANUAL: 'secondary' }
const STATUS_COLOR: Record<string, 'default' | 'success' | 'error'> = { OPEN: 'default', ACCEPTED: 'success', REJECTED: 'error' }
const CLASS_COLOR: Record<Classification, 'success' | 'info' | 'warning' | 'default'> = {
  EXACT_DUPLICATE: 'success', SEMANTICALLY_EQUIVALENT: 'success', STRUCTURALLY_SIMILAR: 'warning', PARTIAL_OVERLAP: 'info', RELATED: 'default',
  NOT_EQUIVALENT: 'default',
}

export function ConfidenceChip({ confidence }: { confidence: string }) {
  const label = confidence === 'MANUAL' ? 'Merged by hand' : `${confidence.charAt(0)}${confidence.slice(1).toLowerCase()} confidence`
  return <Chip size="small" label={label} color={CONFIDENCE_COLOR[confidence] ?? 'default'} variant={confidence === 'LOW' ? 'outlined' : 'filled'} />
}

function StatusLabel({ status, note }: { status: string; note?: string | null }) {
  const chip = <Chip size="small" variant="outlined" color={STATUS_COLOR[status]} label={status === 'OPEN' ? 'To review' : status.charAt(0) + status.slice(1).toLowerCase()} />
  return note ? <Tooltip title={note}><Box component="span" sx={{ display: 'inline-flex', gap: 0.5, alignItems: 'center' }}>{chip}<Typography variant="caption" color="warning.main">changed</Typography></Box></Tooltip> : chip
}

function ClassificationChip({ c }: { c: Classification }) {
  return <Chip size="small" label={CLASSIFICATION_LABEL[c]} color={CLASS_COLOR[c]} variant={c === 'RELATED' ? 'outlined' : 'filled'} />
}

function FieldRef({ side }: { side: FieldSide }) {
  return (
    <Box>
      <Link component={RouterLink} to={`/intel/fields/${side.fieldId}`} sx={{ ...mono, fontWeight: 600 }}>{side.name}</Link>
      <Typography variant="caption" color="text.secondary" component="div">
        {side.repositoryName} · {side.objectName} · {side.normalizedType.toLowerCase()}{side.removed ? ' · removed' : ''}
      </Typography>
    </Box>
  )
}

function ObjectRef({ side }: { side: ObjectSide }) {
  return (
    <Box>
      <Link component={RouterLink} to={`/intel/objects/${side.objectId}`} sx={{ fontWeight: 600 }}>{side.name}</Link>
      <Typography variant="caption" color="text.secondary" component="div">
        {side.repositoryName} · {side.technology.toLowerCase().replace('_', ' ')} · {side.fields} field{side.fields === 1 ? '' : 's'}
        {side.removed ? ' · removed' : ''}
      </Typography>
    </Box>
  )
}

/**
 * The stored analysis: when it last ran, and whether scans since have changed what it compared. It runs only when
 * someone chooses Run analysis (or after scans, if the server is set to); opening a page never starts it.
 */
function AnalysisBar() {
  const client = useQueryClient()
  const can = useAccess().can('STANDARDS_REVIEW')
  const status = useQuery({
    queryKey: analysisKeys.status, queryFn: analysis.status,
    refetchInterval: (q) => (q.state.data?.latest?.status === 'QUEUED' || q.state.data?.latest?.status === 'RUNNING' ? 1500 : false),
  })
  const latest = status.data?.latest ?? undefined
  const shown = latest?.status === 'FAILED' ? latest : (status.data?.lastSucceeded ?? latest)
  const busy = latest?.status === 'QUEUED' || latest?.status === 'RUNNING'
  const stale = !busy && status.data?.outOfDate && !!status.data.lastSucceeded
  const wasBusy = useRef(false)
  useEffect(() => {
    if (wasBusy.current && !busy) client.invalidateQueries({ queryKey: analysisKeys.all })
    wasBusy.current = busy
  }, [busy, client])
  const run = useMutation({ mutationFn: analysis.run, onSuccess: () => client.invalidateQueries({ queryKey: analysisKeys.status }) })
  const repos = status.data?.repositories ?? []
  return (
    <Stack direction="row" spacing={1.5} sx={{ alignItems: 'center' }}>
      <Stack sx={{ maxWidth: 520 }} aria-live="polite">
        <Typography variant="body2" color={shown?.status === 'FAILED' ? 'error' : 'text.secondary'}>
          {busy ? 'Analysing…' : !shown ? 'Not analysed yet: choose Run analysis to compare what the scans found.'
            : `${shown.status === 'FAILED' ? 'The last analysis failed' : 'Last analysed'} ${when(shown.finishedAt)}: ${shown.message ?? ''}`}
        </Typography>
        {stale && (
          <Typography variant="body2" sx={{ color: 'warning.dark' }}>
            {status.data!.scansSince} scan{status.data!.scansSince === 1 ? '' : 's'} since then changed what was found
            {repos.length ? ` (${repos.slice(0, 3).join(', ')}${repos.length > 3 ? ` and ${repos.length - 3} more` : ''})` : ''}.
            {' '}These results don't include {status.data!.scansSince === 1 ? 'it' : 'them'} until the analysis runs again.
          </Typography>
        )}
      </Stack>
      {busy && <CircularProgress size={18} />}
      {can && (
        <Button variant="outlined" startIcon={<PlayArrowIcon />} disabled={busy || run.isPending} onClick={() => run.mutate()}>Run analysis</Button>
      )}
    </Stack>
  )
}

export function EvidenceTable({ evidence }: { evidence: Evidence[] }) {
  return (
    <Table size="small" aria-label="Evidence">
      <TableHead>
        <TableRow><TableCell>Factor</TableCell><TableCell align="right">Score</TableCell><TableCell align="right">Weight</TableCell><TableCell>Why</TableCell></TableRow>
      </TableHead>
      <TableBody>
        {evidence.map((e) => (
          <TableRow key={e.factor}>
            <TableCell sx={{ textTransform: 'capitalize' }}>{e.factor}</TableCell>
            <TableCell align="right">{e.score === null ? <Typography variant="body2" color="text.secondary">no evidence</Typography> : pct(e.score)}</TableCell>
            <TableCell align="right">{e.weight ? pct(e.weight) : '—'}</TableCell>
            <TableCell>{e.detail}</TableCell>
          </TableRow>
        ))}
      </TableBody>
    </Table>
  )
}

/** Accept, reject or reopen, with an optional comment; and every earlier decision, flagged when the evidence changed since. */
function DecisionPanel({ status, note, decisions, onDecide, pending, error }: {
  status: string; note: string | null; decisions: DecisionView[]; onDecide: (d: Decision, comment: string) => void; pending: boolean; error: unknown
}) {
  const can = useAccess().can('STANDARDS_REVIEW')
  const [comment, setComment] = useState('')
  return (
    <Paper variant="outlined" sx={{ p: 2 }}>
      <Stack spacing={1.5}>
        <Stack direction="row" spacing={1} sx={{ alignItems: 'center' }}>
          <Typography variant="subtitle2">Decision</Typography>
          <StatusLabel status={status} />
        </Stack>
        {note && <Alert severity="warning">{note}</Alert>}
        {can ? (
          <>
            <TextField size="small" label="Comment (optional)" value={comment} onChange={(e) => setComment(e.target.value)} multiline minRows={2}
              helperText="Kept with the decision, for whoever reviews this next" />
            <Stack direction="row" spacing={1}>
              {status !== 'ACCEPTED' && <Button variant="contained" disabled={pending} onClick={() => onDecide('ACCEPT', comment)}>Accept</Button>}
              {status !== 'REJECTED' && <Button variant="outlined" color="error" disabled={pending} onClick={() => onDecide('REJECT', comment)}>Reject</Button>}
              {status !== 'OPEN' && <Button disabled={pending} onClick={() => onDecide('REOPEN', comment)}>Reopen</Button>}
            </Stack>
            <ErrorSummary error={error} />
          </>
        ) : <Typography variant="body2" color="text.secondary">Your role can view, but not decide, mappings.</Typography>}
        {decisions.length > 0 && (
          <Box>
            <Typography variant="subtitle2" sx={{ mb: 0.5 }}>History</Typography>
            {decisions.map((d) => (
              <Typography key={d.id} variant="body2" sx={{ mb: 0.5 }}>
                <b>{d.decision.toLowerCase()}</b> by {d.decidedBy ?? 'someone'}, {when(d.decidedAt)}
                {d.comment && <>: “{d.comment}”</>}
                {d.evidenceChangedSince && <Typography component="span" variant="body2" color="warning.main"> (the source has changed since)</Typography>}
              </Typography>
            ))}
          </Box>
        )}
      </Stack>
    </Paper>
  )
}

// ================================================================== field similarity

const STATUSES = [['OPEN', 'To review'], ['ACCEPTED', 'Accepted'], ['REJECTED', 'Rejected'], ['ANY', 'Any']]

function CandidateFilters({ f, set, kind }: {
  f: { q: string; repositoryId: string; status: string; confidence?: string; classification?: string; includeRemoved: boolean }
  set: (p: Record<string, unknown>) => void; kind: 'field' | 'object'
}) {
  const repos = useRepositoryOptions()
  return (
    <Stack direction="row" spacing={1.5} sx={{ mb: 2, flexWrap: 'wrap', rowGap: 1.5, alignItems: 'center' }}>
      <TextField size="small" label="Search" placeholder={kind === 'field' ? 'a field, an object, a proposed name' : 'an object'} value={f.q}
        onChange={(e) => set({ q: e.target.value })} sx={{ width: 260 }} />
      <TextField select size="small" label="Repository" value={f.repositoryId} onChange={(e) => set({ repositoryId: e.target.value })} sx={{ width: 200 }}
        slotProps={{ select: { displayEmpty: true }, inputLabel: { shrink: true } }}>
        <MenuItem value="">All</MenuItem>
        {repos.map((r) => <MenuItem key={r.id} value={r.id}>{r.name}</MenuItem>)}
      </TextField>
      {kind === 'field' ? (
        <TextField select size="small" label="Confidence" value={f.confidence} onChange={(e) => set({ confidence: e.target.value })} sx={{ width: 150 }}
          slotProps={{ select: { displayEmpty: true }, inputLabel: { shrink: true } }}>
          <MenuItem value="">Any</MenuItem>
          {['HIGH', 'MEDIUM', 'LOW', 'MANUAL'].map((c) => <MenuItem key={c} value={c}>{c === 'MANUAL' ? 'Merged by hand' : c.charAt(0) + c.slice(1).toLowerCase()}</MenuItem>)}
        </TextField>
      ) : (
        <TextField select size="small" label="Classification" value={f.classification} onChange={(e) => set({ classification: e.target.value })}
          sx={{ width: 220 }} slotProps={{ select: { displayEmpty: true }, inputLabel: { shrink: true } }}>
          <MenuItem value="">Any</MenuItem>
          {(Object.keys(CLASSIFICATION_LABEL) as Classification[]).filter((c) => c !== 'NOT_EQUIVALENT')
            .map((c) => <MenuItem key={c} value={c}>{CLASSIFICATION_LABEL[c]}</MenuItem>)}
        </TextField>
      )}
      <TextField select size="small" label="Status" value={f.status} onChange={(e) => set({ status: e.target.value })} sx={{ width: 140 }}>
        {STATUSES.map(([v, l]) => <MenuItem key={v} value={v}>{l}</MenuItem>)}
      </TextField>
      <FormControlLabel control={<Switch checked={f.includeRemoved} onChange={(e) => set({ includeRemoved: e.target.checked })} />}
        label="Include removed" />
    </Stack>
  )
}

export function FieldSimilarityPage() {
  const navigate = useNavigate()
  const [f, set] = useFilters({ q: '', repositoryId: '', confidence: '', status: 'OPEN', includeRemoved: false, page: 0, size: 50 })
  const filter: CandidateFilter = { ...f, q: f.q || undefined, repositoryId: f.repositoryId || undefined, confidence: f.confidence || undefined }
  const list = useQuery({ queryKey: analysisKeys.fieldCandidates(filter), queryFn: () => analysis.fieldCandidates(filter), placeholderData: (p) => p })
  return (
    <>
      <IntelHeader title="Field similarity" actions={<AnalysisBar />}
        subtitle="Fields that may mean the same thing, with the evidence for and against. Names alone never make a strong match; nothing is merged until someone accepts it." />
      <Box sx={{ p: 3 }}>
        <CandidateFilters f={f} set={set} kind="field" />
        <ErrorSummary error={list.error} />
        <Paper variant="outlined">
          <Table size="small" aria-label="Field candidates">
            <TableHead>
              <TableRow>
                <TableCell>Field</TableCell><TableCell>Similar field</TableCell><TableCell>Proposed name</TableCell><TableCell align="right">Score</TableCell>
                <TableCell>Confidence</TableCell><TableCell>Conflicts</TableCell><TableCell>Status</TableCell>
              </TableRow>
            </TableHead>
            <TableBody>
              {list.data?.items.map((c) => (
                <TableRow key={c.id} hover sx={{ cursor: 'pointer' }} onClick={(e) => { if (!(e.target as HTMLElement).closest('a')) navigate(`/intel/analysis/fields/${c.id}`) }}>
                  <TableCell><FieldRef side={c.source} /></TableCell>
                  <TableCell><FieldRef side={c.target} /></TableCell>
                  <TableCell sx={mono}>{c.proposedCanonicalName ?? <Tooltip title="These fields are in groups kept apart: some of their fields differ"><span>—</span></Tooltip>}</TableCell>
                  <TableCell align="right">{pct(c.score)}</TableCell>
                  <TableCell><ConfidenceChip confidence={c.confidence} /></TableCell>
                  <TableCell>{c.conflicts.length ? <Tooltip title={c.conflicts.join('; ')}><Typography variant="body2" color="warning.main">{c.conflicts.length}</Typography></Tooltip> : '—'}</TableCell>
                  <TableCell><StatusLabel status={c.status} note={c.statusNote} /></TableCell>
                </TableRow>
              ))}
              {list.data && !list.data.items.length && (
                <TableRow><TableCell colSpan={7}><Typography variant="body2" color="text.secondary" sx={{ py: 2 }}>
                  No candidates{f.status === 'OPEN' ? ' to review' : ''}. Scan repositories, then run the analysis.
                </Typography></TableCell></TableRow>
              )}
            </TableBody>
          </Table>
          {list.data && <TablePagination component="div" count={list.data.total} page={f.page} rowsPerPage={f.size} rowsPerPageOptions={[25, 50, 100]}
            onPageChange={(_, page) => set({ page })} onRowsPerPageChange={(e) => set({ size: Number(e.target.value) })} />}
        </Paper>
      </Box>
    </>
  )
}

function FieldFacts({ side, field }: { side: FieldSide; field: FieldView | null }) {
  const rows: [string, React.ReactNode][] = field ? [
    ['Type', <span key="t" style={mono}>{field.dataType}{field.normalizedType !== field.dataType.toUpperCase() ? ` (${field.normalizedType.toLowerCase()})` : ''}</span>],
    ['Required', field.required ? 'yes' : 'no'],
    ['Length', field.lengthMin !== null || field.lengthMax !== null ? `${field.lengthMin ?? 0}–${field.lengthMax ?? '∞'}` : '—'],
    ['Constraints', Object.keys(field.constraints).length ? <span key="c" style={mono}>{Object.entries(field.constraints).map(([k, v]) => `${k} ${String(v)}`).join('; ')}</span> : '—'],
    ['Values', field.enumValues.length ? field.enumValues.join(', ') : '—'],
    ['Description', field.description ?? '—'],
  ] : []
  return (
    <Paper variant="outlined" sx={{ p: 2, flex: 1, minWidth: 280 }}>
      <FieldRef side={side} />
      <Typography variant="caption" sx={{ ...mono, display: 'block', mb: 1 }} color="text.secondary">{side.path}{field?.line ? `:${field.line}` : ''}</Typography>
      <Table size="small">
        <TableBody>
          {rows.map(([k, v]) => <TableRow key={String(k)}><TableCell sx={{ width: 110, color: 'text.secondary' }}>{k}</TableCell><TableCell>{v}</TableCell></TableRow>)}
        </TableBody>
      </Table>
    </Paper>
  )
}

export function FieldCandidatePage() {
  const { candidateId = '' } = useParams()
  const client = useQueryClient()
  const detail = useQuery({ queryKey: analysisKeys.fieldCandidate(candidateId), queryFn: () => analysis.fieldCandidate(candidateId) })
  const decide = useMutation({
    mutationFn: ({ d, comment }: { d: Decision; comment: string }) => analysis.decideField(candidateId, d, comment),
    onSuccess: (data) => { client.setQueryData(analysisKeys.fieldCandidate(candidateId), data); client.invalidateQueries({ queryKey: analysisKeys.all }) },
  })
  const d = detail.data
  return (
    <>
      <IntelHeader title={d ? `${d.candidate.source.name} ≈ ${d.candidate.target.name}` : 'Field candidate'}
        subtitle={d ? `Proposed canonical name: ${d.candidate.proposedCanonicalName ?? 'none (their groups differ)'}` : undefined}
        actions={<Button component={RouterLink} to="/intel/analysis/fields">All field candidates</Button>} />
      <Box sx={{ p: 3 }}>
        <ErrorSummary error={detail.error} />
        {d && (
          <Stack spacing={2}>
            <Stack direction="row" spacing={1} sx={{ alignItems: 'center' }}>
              <ConfidenceChip confidence={d.candidate.confidence} />
              <Typography variant="body2">Score {pct(d.candidate.score)}</Typography>
            </Stack>
            {d.candidate.conflicts.length > 0 && (
              <Alert severity="warning"><b>Conflicts:</b> {d.candidate.conflicts.join('; ')}</Alert>
            )}
            <Stack direction={{ xs: 'column', md: 'row' }} spacing={2}>
              <FieldFacts side={d.candidate.source} field={d.sourceField} />
              <FieldFacts side={d.candidate.target} field={d.targetField} />
            </Stack>
            <Paper variant="outlined">
              <Typography variant="subtitle2" sx={{ px: 2, pt: 1.5 }}>Evidence</Typography>
              <EvidenceTable evidence={d.evidence} />
            </Paper>
            <DecisionPanel status={d.candidate.status} note={d.candidate.statusNote} decisions={d.decisions} pending={decide.isPending} error={decide.error}
              onDecide={(dd, comment) => decide.mutate({ d: dd, comment })} />
          </Stack>
        )}
      </Box>
    </>
  )
}

// ================================================================== object similarity

export function ObjectSimilarityPage() {
  const navigate = useNavigate()
  const [f, set] = useFilters({ q: '', repositoryId: '', classification: '', status: 'OPEN', includeRemoved: false, page: 0, size: 50 })
  const filter: CandidateFilter = { ...f, q: f.q || undefined, repositoryId: f.repositoryId || undefined, classification: f.classification || undefined }
  const list = useQuery({ queryKey: analysisKeys.objectCandidates(filter), queryFn: () => analysis.objectCandidates(filter), placeholderData: (p) => p })
  return (
    <>
      <IntelHeader title="Object similarity" actions={<AnalysisBar />}
        subtitle="Objects compared field by field and classified. Objects are never merged automatically: consolidation is only recommended where the evidence supports it." />
      <Box sx={{ p: 3 }}>
        <CandidateFilters f={f} set={set} kind="object" />
        <ErrorSummary error={list.error} />
        <Paper variant="outlined">
          <Table size="small" aria-label="Object candidates">
            <TableHead>
              <TableRow>
                <TableCell>Object</TableCell><TableCell>Compared with</TableCell><TableCell>Classification</TableCell><TableCell align="right">Score</TableCell>
                <TableCell align="right">Fields matched</TableCell><TableCell align="right">Conflicts</TableCell><TableCell>Status</TableCell>
              </TableRow>
            </TableHead>
            <TableBody>
              {list.data?.items.map((c) => (
                <TableRow key={c.id} hover sx={{ cursor: 'pointer' }} onClick={(e) => { if (!(e.target as HTMLElement).closest('a')) navigate(`/intel/analysis/objects/${c.id}`) }}>
                  <TableCell><ObjectRef side={c.source} /></TableCell>
                  <TableCell><ObjectRef side={c.target} /></TableCell>
                  <TableCell>
                    <Stack direction="row" spacing={0.5}><ClassificationChip c={c.classification} />
                      {c.consolidate && <Tooltip title="The evidence supports one canonical object for both"><Chip size="small" variant="outlined" color="success" label="consolidate" /></Tooltip>}
                    </Stack>
                  </TableCell>
                  <TableCell align="right">{pct(c.score)}</TableCell>
                  <TableCell align="right">{c.matched} <Typography component="span" variant="caption" color="text.secondary">(+{c.onlySource} / +{c.onlyTarget})</Typography></TableCell>
                  <TableCell align="right">{c.conflicts || '—'}</TableCell>
                  <TableCell><StatusLabel status={c.status} note={c.statusNote} /></TableCell>
                </TableRow>
              ))}
              {list.data && !list.data.items.length && (
                <TableRow><TableCell colSpan={7}><Typography variant="body2" color="text.secondary" sx={{ py: 2 }}>No object candidates here.</Typography></TableCell></TableRow>
              )}
            </TableBody>
          </Table>
          {list.data && <TablePagination component="div" count={list.data.total} page={f.page} rowsPerPage={f.size} rowsPerPageOptions={[25, 50, 100]}
            onPageChange={(_, page) => set({ page })} onRowsPerPageChange={(e) => set({ size: Number(e.target.value) })} />}
        </Paper>
      </Box>
    </>
  )
}

/** The comparison of two objects: matched fields side by side, what only one has, conflicts and evidence. */
function ObjectComparison({ d }: { d: ObjectCandidateDetail }) {
  const c = d.candidate
  return (
    <Stack spacing={2}>
      <Stack direction="row" spacing={1} sx={{ alignItems: 'center', flexWrap: 'wrap' }}>
        <ClassificationChip c={c.classification} />
        <Typography variant="body2">Score {pct(c.score)}</Typography>
      </Stack>
      <Alert severity={c.consolidate ? 'success' : c.conflicts ? 'warning' : 'info'}>{c.recommendation}</Alert>
      <Paper variant="outlined">
        <Table size="small" aria-label="Matched fields">
          <TableHead>
            <TableRow><TableCell>{c.source.name}</TableCell><TableCell>{c.target.name}</TableCell><TableCell align="right">Score</TableCell>
              <TableCell>Confidence</TableCell><TableCell>Conflicts</TableCell></TableRow>
          </TableHead>
          <TableBody>
            {d.matched.map((m) => (
              <TableRow key={m.sourceFieldId}>
                <TableCell sx={mono}>{m.source}</TableCell><TableCell sx={mono}>{m.target}</TableCell><TableCell align="right">{pct(m.score)}</TableCell>
                <TableCell><ConfidenceChip confidence={m.confidence} /></TableCell>
                <TableCell>{m.conflicts.length ? <Typography variant="body2" color="warning.main">{m.conflicts.join('; ')}</Typography> : '—'}</TableCell>
              </TableRow>
            ))}
            {d.onlySource.map((n) => (
              <TableRow key={`a-${n}`}><TableCell sx={mono}>{n}</TableCell><TableCell colSpan={4}><Typography variant="body2" color="text.secondary">only in {c.source.name}</Typography></TableCell></TableRow>
            ))}
            {d.onlyTarget.map((n) => (
              <TableRow key={`b-${n}`}><TableCell><Typography variant="body2" color="text.secondary">only in {c.target.name}</Typography></TableCell><TableCell sx={mono}>{n}</TableCell><TableCell colSpan={3} /></TableRow>
            ))}
          </TableBody>
        </Table>
      </Paper>
      <Paper variant="outlined">
        <Typography variant="subtitle2" sx={{ px: 2, pt: 1.5 }}>Evidence</Typography>
        <EvidenceTable evidence={d.evidence} />
      </Paper>
    </Stack>
  )
}

function useObjectDecision(candidateId: string) {
  const client = useQueryClient()
  return useMutation({
    mutationFn: ({ d, comment }: { d: Decision; comment: string }) => analysis.decideObject(candidateId, d, comment),
    onSuccess: (data) => { client.setQueryData(analysisKeys.objectCandidate(candidateId), data); client.invalidateQueries({ queryKey: analysisKeys.all }) },
  })
}

export function ObjectCandidatePage() {
  const { candidateId = '' } = useParams()
  const detail = useQuery({ queryKey: analysisKeys.objectCandidate(candidateId), queryFn: () => analysis.objectCandidate(candidateId) })
  const decide = useObjectDecision(candidateId)
  const d = detail.data
  return (
    <>
      <IntelHeader title={d ? `${d.candidate.source.name} / ${d.candidate.target.name}` : 'Object candidate'}
        subtitle={d ? `${d.candidate.source.repositoryName} · ${d.candidate.target.repositoryName}` : undefined}
        actions={d && <Button component={RouterLink} to={`/intel/workbench/${d.candidate.source.objectId}`}>Open in workbench</Button>} />
      <Box sx={{ p: 3 }}>
        <ErrorSummary error={detail.error} />
        {d && (
          <Stack spacing={2}>
            <ObjectComparison d={d} />
            <DecisionPanel status={d.candidate.status} note={d.candidate.statusNote} decisions={d.decisions} pending={decide.isPending} error={decide.error}
              onDecide={(dd, comment) => decide.mutate({ d: dd, comment })} />
          </Stack>
        )}
      </Box>
    </>
  )
}

// ================================================================== duplicates

/**
 * Duplicate candidates as a tree: proposed names (a page at a time), each opened to its repositories, each opened to its
 * fields. Only what is opened is loaded; the groups themselves are the stored analysis, worked out once on the server.
 */
export function DuplicatesPage() {
  const repos = useRepositoryOptions()
  const [f, set] = useFilters({ repositoryId: '', crossRepository: false, q: '', page: 0, size: 50 })
  const [find, setFind] = useState(f.q)
  useEffect(() => {
    const t = setTimeout(() => { if (find !== f.q) set({ q: find }) }, 300)
    return () => clearTimeout(t)
  }, [find]) // eslint-disable-line react-hooks/exhaustive-deps
  const filter = { repositoryId: f.repositoryId || undefined, crossRepository: f.crossRepository || undefined, q: f.q || undefined, page: f.page, size: f.size }
  // Stored results: kept between visits; refreshed when an analysis or a review decision changes them.
  const groups = useQuery({ queryKey: analysisKeys.duplicateGroups(filter), queryFn: () => analysis.duplicateGroups(filter), staleTime: 5 * 60_000 })
  const [open, setOpen] = useState<Record<string, boolean>>({})
  return (
    <>
      <IntelHeader title="Duplicate candidates" actions={<AnalysisBar />}
        subtitle="Fields that look like one thing, grouped with the name they could share. Open a name to see its repositories, and a repository to see its fields. Groups never join fields known to differ, nor pairs someone rejected." />
      <Box sx={{ p: 3 }}>
        <Stack direction="row" spacing={1.5} sx={{ mb: 2, alignItems: 'center', flexWrap: 'wrap' }}>
          <TextField size="small" label="Find a name, field or object" value={find} onChange={(e) => setFind(e.target.value)} sx={{ width: 260 }} />
          <TextField select size="small" label="Repository" value={f.repositoryId} onChange={(e) => set({ repositoryId: e.target.value })} sx={{ width: 220 }}
            slotProps={{ select: { displayEmpty: true }, inputLabel: { shrink: true } }}>
            <MenuItem value="">All</MenuItem>
            {repos.map((r) => <MenuItem key={r.id} value={r.id}>{r.name}</MenuItem>)}
          </TextField>
          <FormControlLabel control={<Switch checked={f.crossRepository} onChange={(e) => set({ crossRepository: e.target.checked })} />}
            label="Across repositories only" />
          <Box sx={{ flex: 1 }} />
          {groups.data && (
            <Typography variant="body2" color="text.secondary">{groups.data.total} group{groups.data.total === 1 ? '' : 's'}</Typography>
          )}
        </Stack>
        <ErrorSummary error={groups.error} />
        {groups.isLoading && <CircularProgress size={24} />}
        {groups.data && !groups.data.items.length && <Typography variant="body2" color="text.secondary">No duplicate groups.</Typography>}
        {!!groups.data?.items.length && (
          <Paper variant="outlined">
            <List role="tree" aria-label="Duplicate groups" disablePadding>
              {groups.data.items.map((g, i) => (
                <Box key={g.key} component="li" role="treeitem" aria-expanded={!!open[g.key]} aria-label={g.proposedCanonicalName}
                  sx={{ listStyle: 'none', borderTop: i ? 1 : 0, borderColor: 'divider' }}>
                  <ListItemButton onClick={() => setOpen((o) => ({ ...o, [g.key]: !o[g.key] }))} sx={{ gap: 1.5, py: 1 }}>
                    {open[g.key] ? <ExpandMoreIcon fontSize="small" /> : <ChevronRightIcon fontSize="small" />}
                    <Typography sx={{ ...mono, fontSize: 14, fontWeight: 600 }}>{g.proposedCanonicalName}</Typography>
                    <Typography variant="body2" color="text.secondary">
                      {g.fields} fields in {g.repositories} repositor{g.repositories === 1 ? 'y' : 'ies'} · {g.accepted} accepted, {g.open} to review
                    </Typography>
                    <Box sx={{ flex: 1 }} />
                    <Chip size="small" variant="outlined" label={`weakest link: ${g.weakestConfidence.toLowerCase()}`} />
                  </ListItemButton>
                  {open[g.key] && <DuplicateGroupBranch groupKey={g.key} />}
                </Box>
              ))}
            </List>
            <TablePagination component="div" count={groups.data.total} page={f.page} rowsPerPage={f.size} rowsPerPageOptions={[25, 50, 100]}
              onPageChange={(_, page) => set({ page })} onRowsPerPageChange={(e) => set({ size: Number(e.target.value), page: 0 })} />
          </Paper>
        )}
      </Box>
    </>
  )
}

/** An opened group: its repositories, each opened to its fields, and what can be done with the fields chosen. */
function DuplicateGroupBranch({ groupKey }: { groupKey: string }) {
  const client = useQueryClient()
  const can = useAccess().can('STANDARDS_REVIEW')
  const detail = useQuery({ queryKey: analysisKeys.duplicateGroup(groupKey), queryFn: () => analysis.duplicateGroup(groupKey), staleTime: 5 * 60_000 })
  const [selected, setSelected] = useState<string[]>([])
  const [openRepo, setOpenRepo] = useState<Record<string, boolean>>({})
  const merge = useMutation({
    mutationFn: (ids: string[]) => analysis.merge(ids),
    onSuccess: () => { setSelected([]); client.invalidateQueries({ queryKey: analysisKeys.all }) },
  })
  if (detail.isLoading) return <Box sx={{ pl: 6, py: 1 }}><CircularProgress size={18} /></Box>
  if (detail.error) return <Box sx={{ pl: 6, pr: 2, pb: 1 }}><ErrorSummary error={detail.error} /></Box>
  const d = detail.data!
  const all = d.repositories.flatMap((r) => r.members.map((m) => m.fieldId))
  // Few repositories: open them all; many: let the reader choose.
  const isOpen = (id: string) => openRepo[id] ?? d.repositories.length <= 3
  const toggle = (ids: string[], on: boolean) => setSelected((s) => (on ? [...new Set([...s, ...ids])] : s.filter((x) => !ids.includes(x))))
  return (
    <Box sx={{ pl: 5, pr: 2, pb: 1.5 }}>
      <Stack direction="row" spacing={1} sx={{ alignItems: 'center', mb: 0.5 }}>
        <DraftFieldButton fieldIds={selected.length ? selected : all}
          label={selected.length ? `Draft canonical field from ${selected.length}` : 'Draft canonical field'} />
        {can && (
          <Tooltip title="Accept the selected fields as one: every pair becomes an accepted mapping">
            <span><Button size="small" disabled={selected.length < 2 || merge.isPending} onClick={() => merge.mutate(selected)}>
              Accept selected as one ({selected.length})
            </Button></span>
          </Tooltip>
        )}
      </Stack>
      <ErrorSummary error={merge.error} />
      <List role="group" disablePadding>
        {d.repositories.map((r) => {
          const ids = r.members.map((m) => m.fieldId)
          const chosen = ids.filter((id) => selected.includes(id)).length
          return (
            <Box key={r.repositoryId} component="li" role="treeitem" aria-expanded={isOpen(r.repositoryId)} aria-label={r.repositoryName ?? 'repository'}
              sx={{ listStyle: 'none' }}>
              <Stack direction="row" sx={{ alignItems: 'center' }}>
                {can && (
                  <Checkbox size="small" checked={chosen === ids.length} indeterminate={chosen > 0 && chosen < ids.length}
                    onChange={(e) => toggle(ids, e.target.checked)} slotProps={{ input: { 'aria-label': `Select every field in ${r.repositoryName}` } }} />
                )}
                <ListItemButton dense onClick={() => setOpenRepo((o) => ({ ...o, [r.repositoryId]: !isOpen(r.repositoryId) }))} sx={{ gap: 1, borderRadius: 1 }}>
                  {isOpen(r.repositoryId) ? <ExpandMoreIcon fontSize="small" /> : <ChevronRightIcon fontSize="small" />}
                  <Typography variant="body2" sx={{ fontWeight: 600 }}>{r.repositoryName ?? '—'}</Typography>
                  <Typography variant="body2" color="text.secondary">{r.members.length} field{r.members.length === 1 ? '' : 's'}</Typography>
                </ListItemButton>
              </Stack>
              {isOpen(r.repositoryId) && (
                <Table size="small" aria-label={`Fields in ${r.repositoryName}`} sx={{ ml: can ? 4 : 0, width: 'auto' }}>
                  <TableBody>
                    {r.members.map((m) => (
                      <TableRow key={m.fieldId} role="treeitem">
                        {can && (
                          <TableCell padding="checkbox">
                            <Checkbox size="small" checked={selected.includes(m.fieldId)} slotProps={{ input: { 'aria-label': `Select ${m.objectName}.${m.name}` } }}
                              onChange={(e) => toggle([m.fieldId], e.target.checked)} />
                          </TableCell>
                        )}
                        <TableCell><FieldRef side={m} /></TableCell>
                        <TableCell sx={{ ...mono, color: 'text.secondary' }}>{m.path}</TableCell>
                      </TableRow>
                    ))}
                  </TableBody>
                </Table>
              )}
            </Box>
          )
        })}
      </List>
    </Box>
  )
}

// ================================================================== review workbench

/** Three panes: discovered objects (left), the comparison in hand (centre), and what a canonical object could look like (right). */
export function WorkbenchPage() {
  const { objectId } = useParams()
  const navigate = useNavigate()
  const [q, setQ] = useState('')
  // The comparison picked, for the object it was picked on: another object starts from its best comparison.
  const [pick, setPick] = useState<{ objectId?: string; id: string } | null>(null)
  const comparisonId = pick?.objectId === objectId ? pick?.id : null
  const setComparisonId = (id: string) => setPick({ objectId, id })
  const objects = useQuery({ queryKey: intelKeys.objects({ q, size: 100 }), queryFn: () => intel.objects({ q: q || undefined, size: 100 }), placeholderData: (p) => p })
  const wb = useQuery({ queryKey: analysisKeys.workbench(objectId ?? ''), queryFn: () => analysis.workbench(objectId!), enabled: !!objectId })
  const chosen: ObjectCandidateRow | undefined = wb.data?.comparisons.find((c) => c.id === comparisonId) ?? wb.data?.comparisons[0]
  const comparison = useQuery({ queryKey: analysisKeys.objectCandidate(chosen?.id ?? ''), queryFn: () => analysis.objectCandidate(chosen!.id), enabled: !!chosen })
  const decide = useObjectDecision(chosen?.id ?? '')
  const pane = { p: 2, overflow: 'auto', minHeight: 0 }
  return (
    <>
      <IntelHeader title="Review workbench" actions={<AnalysisBar />}
        subtitle="Pick a discovered object, compare it with what it resembles, and see the canonical object the evidence suggests. Discovered definitions are never changed." />
      <Box sx={{ display: 'grid', gridTemplateColumns: { xs: '1fr', lg: '280px minmax(0, 1fr) 360px' }, gap: 0, height: { lg: 'calc(100vh - 180px)' } }}>
        <Box component="section" aria-label="Discovered objects" sx={{ ...pane, borderRight: 1, borderColor: 'divider' }}>
          <TextField size="small" fullWidth label="Find an object" value={q} onChange={(e) => setQ(e.target.value)} sx={{ mb: 1 }} />
          <List dense disablePadding>
            {objects.data?.items.map((o) => (
              <ListItemButton key={o.id} selected={o.id === objectId} onClick={() => navigate(`/intel/workbench/${o.id}`)}>
                <ListItemText primary={o.name} secondary={`${o.repositoryName} · ${o.fields} fields`} />
              </ListItemButton>
            ))}
          </List>
        </Box>
        <Box component="section" aria-label="Comparison" sx={{ ...pane, borderRight: 1, borderColor: 'divider' }}>
          {!objectId && <Typography color="text.secondary">Choose an object on the left.</Typography>}
          <ErrorSummary error={wb.error ?? comparison.error} />
          {wb.data && (
            <Stack spacing={2}>
              <Box>
                <ObjectRef side={wb.data.object} />
                <Typography variant="caption" sx={{ ...mono }} color="text.secondary">{wb.data.object.path}</Typography>
              </Box>
              {wb.data.comparisons.length === 0
                ? <Alert severity="info">Nothing similar found for this object (or every comparison was rejected).</Alert>
                : (
                  <TextField select size="small" label="Compared with" value={chosen?.id ?? ''} onChange={(e) => setComparisonId(e.target.value)}>
                    {wb.data.comparisons.map((c) => {
                      const other = c.source.objectId === objectId ? c.target : c.source
                      return <MenuItem key={c.id} value={c.id}>{other.name} ({other.repositoryName}) · {CLASSIFICATION_LABEL[c.classification]} · {pct(c.score)}</MenuItem>
                    })}
                  </TextField>
                )}
              {comparison.data && (
                <>
                  <ObjectComparison d={comparison.data} />
                  <DecisionPanel status={comparison.data.candidate.status} note={comparison.data.candidate.statusNote} decisions={comparison.data.decisions}
                    pending={decide.isPending} error={decide.error} onDecide={(dd, comment) => decide.mutate({ d: dd, comment })} />
                </>
              )}
            </Stack>
          )}
        </Box>
        <Box component="section" aria-label="Canonical recommendation" sx={{ ...pane, bgcolor: 'background.default' }}>
          {wb.data && (
            <Stack spacing={1.5}>
              <Typography variant="overline" color="text.secondary">Recommended canonical object</Typography>
              <Typography variant="h6" sx={mono}>{wb.data.proposal.name}</Typography>
              <Typography variant="body2" color="text.secondary">
                Based on {wb.data.proposal.basedOn.map((o) => `${o.name} (${o.repositoryName})`).join(', ')}.
                A recommendation only: canonical definitions are published after approval.
              </Typography>
              <DraftObjectButton discoveredObjectId={wb.data.object.objectId} name={wb.data.proposal.name} />
              {wb.data.proposal.notes.map((n) => <Alert key={n} severity="info" sx={{ py: 0 }}>{n}</Alert>)}
              <Table size="small" aria-label="Recommended fields">
                <TableHead><TableRow><TableCell>Field</TableCell><TableCell>Type</TableCell><TableCell align="right">Sources</TableCell></TableRow></TableHead>
                <TableBody>
                  {wb.data.proposal.fields.map((pf, i) => (
                    <TableRow key={`${pf.proposedCanonicalName}-${i}`}>
                      <TableCell sx={mono}>
                        {pf.proposedCanonicalName}
                        {pf.conflicts.length > 0 && <Tooltip title={pf.conflicts.join('; ')}><Typography component="span" color="warning.main"> ⚠</Typography></Tooltip>}
                      </TableCell>
                      <TableCell sx={{ ...mono, color: 'text.secondary' }}>{pf.normalizedType.toLowerCase()}</TableCell>
                      <TableCell align="right">
                        <Tooltip title={pf.sources.map((s) => `${s.repositoryName}: ${s.objectName}.${s.name}`).join('\n')}>
                          <span>{pf.sources.length}</span>
                        </Tooltip>
                      </TableCell>
                    </TableRow>
                  ))}
                </TableBody>
              </Table>
            </Stack>
          )}
        </Box>
      </Box>
    </>
  )
}
