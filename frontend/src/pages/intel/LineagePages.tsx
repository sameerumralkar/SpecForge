import { useMemo, useState } from 'react'
import { Link as RouterLink, useNavigate } from 'react-router'
import { useQuery } from '@tanstack/react-query'
import {
  Alert, Autocomplete, Box, Button, Chip, LinearProgress, Link, Paper, Stack, Tab, Table, TableBody, TableCell, TableHead, TableRow, Tabs,
  TextField, ToggleButton, ToggleButtonGroup, Tooltip, Typography,
} from '@mui/material'
import {
  BASIS_LABEL, LEVEL_LABEL, lineageApi, lineageKeys, NODE_LABEL, NODE_TYPES, type Basis, type ContractChange, type ImpactItem, type ImpactReport,
  type Level, type Lineage, type LineageNode, type StartType,
} from '../../api/lineage'
import { registry, registryKeys, VERSION_STATUS_LABEL } from '../../api/registry'
import { intel, intelKeys, type ScanStatus } from '../../api/intel'
import { api } from '../../api/client'
import { ErrorSummary } from '../../components/ErrorSummary'
import { IntelHeader } from './IntelLayout'
import { useFilters } from './InventoryPages'
import { mono, StatusChip, when } from './parts'

// ================================================================== shared bits

const LEVEL_COLOR: Record<Level, 'success' | 'info' | 'default' | 'warning' | 'error'> = {
  ADDITIVE: 'success', COMPATIBLE: 'info', UNKNOWN: 'default', POTENTIALLY_BREAKING: 'warning', BREAKING: 'error',
}

/** A compatibility verdict: always a word, never colour alone. */
export function LevelChip({ level, prefix }: { level: Level | null | undefined; prefix?: string }) {
  if (!level) return <Typography component="span" variant="body2" color="text.secondary">—</Typography>
  return <Chip size="small" color={LEVEL_COLOR[level]} variant={level === 'UNKNOWN' ? 'outlined' : 'filled'}
    label={`${prefix ? `${prefix}: ` : ''}${LEVEL_LABEL[level]}`} />
}

const BASIS_COLOR: Record<Basis, 'default' | 'success' | 'warning' | 'info'> = {
  SCANNED: 'default', APPROVED: 'success', PROPOSED: 'warning', DRAFT: 'info', RECORDED: 'default',
}

function BasisChip({ basis }: { basis: Basis }) {
  return <Chip size="small" variant="outlined" color={BASIS_COLOR[basis]} label={BASIS_LABEL[basis]} />
}

const STARTS: StartType[] = ['DISCOVERED_OBJECT', 'DISCOVERED_FIELD', 'CANONICAL_FIELD', 'CANONICAL_OBJECT', 'PROJECT_FIELD', 'SPEC_OBJECT', 'ENDPOINT']

/** Where a lineage item opens in SpecForge. */
function pageOf(n: LineageNode): string | null {
  switch (n.type) {
    case 'REPOSITORY': return `/intel/repositories/${n.id}`
    case 'SOURCE_FILE': return n.repositoryId ? `/intel/repositories/${n.repositoryId}` : null
    case 'DISCOVERED_OBJECT': return `/intel/objects/${n.id}`
    case 'DISCOVERED_FIELD': return `/intel/fields/${n.id}`
    case 'CANONICAL_FIELD': return `/intel/registry/fields/${n.id}`
    case 'CANONICAL_OBJECT': return `/intel/registry/objects/${n.id}`
    case 'PROJECT_FIELD': return n.projectId ? `/projects/${n.projectId}/fields` : null
    case 'SPEC_OBJECT': return n.projectId ? `/projects/${n.projectId}/payloads/${n.id}` : null
    case 'ENDPOINT': return n.projectId ? `/projects/${n.projectId}/endpoints/${n.id}` : null
  }
}

// ================================================================== lineage

interface Option { type: StartType; id: string; label: string; detail: string }

/** Finds the thing to start from: canonical or discovered, by name. */
function StartPicker({ mode, onPick }: { mode: 'objects' | 'fields'; onPick: (o: Option) => void }) {
  const [source, setSource] = useState<'canonical' | 'discovered'>('canonical')
  const [q, setQ] = useState('')
  const kind = mode === 'objects' ? 'OBJECT' : 'FIELD'
  const canonical = useQuery({
    queryKey: registryKeys.list(kind, { q }), queryFn: () => registry.list(kind, { q }), enabled: source === 'canonical',
  })
  const discoveredObjects = useQuery({
    queryKey: intelKeys.objects({ q, size: 20 }), queryFn: () => intel.objects({ q, size: 20 }), enabled: source === 'discovered' && mode === 'objects',
  })
  const discoveredFields = useQuery({
    queryKey: intelKeys.fields({ q, size: 20 }), queryFn: () => intel.fields({ q, size: 20 }), enabled: source === 'discovered' && mode === 'fields',
  })
  const options: Option[] = source === 'canonical'
    ? (canonical.data ?? []).map((s) => ({ type: kind === 'OBJECT' ? 'CANONICAL_OBJECT' : 'CANONICAL_FIELD', id: s.id, label: s.name,
      detail: [s.domainName, s.currentVersion ? `v${s.currentVersion} approved` : 'not approved yet'].filter(Boolean).join(' · ') }))
    : mode === 'objects'
      ? (discoveredObjects.data?.items ?? []).map((o) => ({ type: 'DISCOVERED_OBJECT', id: o.id, label: o.name, detail: `${o.repositoryName ?? ''} · ${o.path ?? ''}` }))
      : (discoveredFields.data?.items ?? []).map((f) => ({ type: 'DISCOVERED_FIELD', id: f.id, label: `${f.objectName}.${f.name}`,
        detail: `${f.repositoryName ?? ''} · ${f.dataType}` }))
  return (
    <Stack direction={{ xs: 'column', md: 'row' }} spacing={2} sx={{ alignItems: { md: 'center' } }}>
      <ToggleButtonGroup size="small" exclusive value={source} onChange={(_, v) => v && setSource(v)} aria-label="Start from">
        <ToggleButton value="canonical">Canonical</ToggleButton>
        <ToggleButton value="discovered">Discovered</ToggleButton>
      </ToggleButtonGroup>
      <Autocomplete sx={{ flex: 1, maxWidth: 560 }} size="small" options={options} filterOptions={(o) => o}
        getOptionLabel={(o) => o.label} isOptionEqualToValue={(a, b) => a.id === b.id}
        onInputChange={(_, v) => setQ(v)} onChange={(_, o) => o && onPick(o)}
        renderOption={(props, o) => (
          <li {...props} key={o.id}>
            <Box><Box sx={{ ...mono }}>{o.label}</Box><Typography variant="caption" color="text.secondary">{o.detail}</Typography></Box>
          </li>
        )}
        renderInput={(p) => <TextField {...p} label={`Find a ${source} ${mode === 'objects' ? 'object' : 'field'}`} />} />
    </Stack>
  )
}

export function LineagePage({ mode }: { mode: 'objects' | 'fields' }) {
  const [f, set] = useFilters({ type: '', id: '' })
  const type = (STARTS.includes(f.type as StartType) ? f.type : '') as StartType | ''
  const lineage = useQuery({ queryKey: lineageKeys.lineage(type, f.id), queryFn: () => lineageApi.lineage(type as StartType, f.id), enabled: !!type && !!f.id })
  return (
    <>
      <IntelHeader title={mode === 'objects' ? 'Object lineage' : 'Field lineage'}
        subtitle="Repository → source file → discovered object → field → canonical field → canonical object → project field inventory → API specification → endpoint. Only stored links: nothing is matched by name." />
      <Box sx={{ p: 3 }}>
        <Stack spacing={2}>
          <StartPicker mode={mode} onPick={(o) => set({ type: o.type, id: o.id })} />
          <ErrorSummary error={lineage.error} />
          {!f.id && <Typography variant="body2" color="text.secondary">Choose where to start. Select any item in the lineage to see how it is linked, and trace again from it.</Typography>}
          {lineage.isLoading && <LinearProgress />}
          {lineage.data && <LineageView key={lineage.data.start} lineage={lineage.data} onTrace={(n) => set({ type: n.type, id: n.id })} />}
        </Stack>
      </Box>
    </>
  )
}

function LineageView({ lineage, onTrace }: { lineage: Lineage; onTrace: (n: LineageNode) => void }) {
  const navigate = useNavigate()
  const [selected, setSelected] = useState<string>(lineage.start)
  const [hideProposed, setHideProposed] = useState(false)
  const nodes = useMemo(() => new Map(lineage.nodes.map((n) => [n.key, n])), [lineage])
  const edges = lineage.edges.filter((e) => !hideProposed || e.basis !== 'PROPOSED')
  const linked = new Set(edges.filter((e) => e.from === selected || e.to === selected).flatMap((e) => [e.from, e.to]))
  const columns = NODE_TYPES.filter((t) => lineage.nodes.some((n) => n.type === t))
  const sel = nodes.get(selected) ?? nodes.get(lineage.start)!
  const own = edges.filter((e) => e.from === sel.key || e.to === sel.key)
  const page = pageOf(sel)
  return (
    <Stack spacing={2}>
      {lineage.notes.map((n) => <Alert key={n} severity={n.startsWith('Only the first') ? 'warning' : 'info'}>{n}</Alert>)}
      <Stack direction="row" spacing={1} sx={{ alignItems: 'center', flexWrap: 'wrap', rowGap: 1 }}>
        <Typography variant="body2" color="text.secondary">Links:</Typography>
        {(['SCANNED', 'APPROVED', 'PROPOSED', 'DRAFT', 'RECORDED'] as Basis[]).map((b) => <BasisChip key={b} basis={b} />)}
        <Box sx={{ flex: 1 }} />
        <ToggleButton size="small" value="hide" selected={hideProposed} onChange={() => setHideProposed(!hideProposed)}>
          Confirmed links only
        </ToggleButton>
      </Stack>
      <Box sx={{ display: 'grid', gridTemplateColumns: `repeat(${columns.length}, minmax(210px, 1fr))`, gap: 1.5, overflowX: 'auto', pb: 1 }}
        role="list" aria-label="Lineage">
        {columns.map((t) => (
          <Box key={t} role="listitem" aria-label={NODE_LABEL[t]}>
            <Typography variant="overline" color="text.secondary" sx={{ display: 'block', mb: 0.5 }}>
              {NODE_LABEL[t]} ({lineage.counts[t] ?? 0})
            </Typography>
            <Stack spacing={1}>
              {lineage.nodes.filter((n) => n.type === t).map((n) => {
                const isSel = n.key === sel.key
                const near = linked.has(n.key)
                return (
                  <Paper key={n.key} variant="outlined" component="button" type="button" onClick={() => setSelected(n.key)}
                    aria-pressed={isSel} aria-label={`${NODE_LABEL[n.type]} ${n.name}`}
                    sx={{ p: 1, textAlign: 'left', cursor: 'pointer', font: 'inherit', color: 'inherit', bgcolor: 'background.paper',
                      borderColor: isSel ? 'primary.main' : near ? 'primary.light' : 'divider', borderWidth: isSel ? 2 : 1,
                      opacity: n.removed ? 0.7 : 1, outlineOffset: 2 }}>
                    <Box sx={{ ...mono, fontWeight: n.key === lineage.start ? 700 : 500, wordBreak: 'break-all' }}>{n.name}</Box>
                    {n.detail && <Typography variant="caption" color="text.secondary" sx={{ display: 'block' }}>{n.detail}</Typography>}
                    <Stack direction="row" spacing={0.5} sx={{ mt: 0.5, flexWrap: 'wrap', rowGap: 0.5 }}>
                      {n.key === lineage.start && <Chip size="small" color="primary" label="Start" />}
                      {n.status && <Chip size="small" variant="outlined" label={n.status} />}
                    </Stack>
                  </Paper>
                )
              })}
            </Stack>
          </Box>
        ))}
      </Box>

      <Paper variant="outlined" sx={{ p: 2 }} component="section" aria-label="Selected item">
        <Stack direction={{ xs: 'column', md: 'row' }} spacing={1} sx={{ alignItems: { md: 'center' }, mb: 1 }}>
          <Box sx={{ flex: 1 }}>
            <Typography variant="subtitle2">{NODE_LABEL[sel.type]}</Typography>
            <Box sx={{ ...mono, fontWeight: 600 }}>{sel.name}</Box>
          </Box>
          {page && <Button onClick={() => navigate(page)}>Open</Button>}
          {sel.key !== lineage.start && STARTS.includes(sel.type as StartType) && (
            <Button variant="outlined" onClick={() => { onTrace(sel); setSelected(sel.key) }}>Trace from here</Button>
          )}
        </Stack>
        {sel.facts.length > 0 && (
          <Box component="ul" sx={{ m: 0, mb: 1, pl: 2.5 }}>{sel.facts.map((x) => <li key={x}><Typography variant="body2">{x}</Typography></li>)}</Box>
        )}
        {own.length === 0 ? <Typography variant="body2" color="text.secondary">No links.</Typography> : (
          <Table size="small" aria-label="Links of the selected item">
            <TableHead><TableRow><TableCell>From</TableCell><TableCell>Link</TableCell><TableCell>To</TableCell><TableCell>Known by</TableCell><TableCell>Detail</TableCell></TableRow></TableHead>
            <TableBody>
              {own.map((e) => {
                const a = nodes.get(e.from)!, b = nodes.get(e.to)!
                return (
                  <TableRow key={`${e.from}>${e.to}>${e.relation}`}>
                    <TableCell><Link component="button" onClick={() => setSelected(a.key)} sx={mono}>{a.name}</Link></TableCell>
                    <TableCell>{e.relation}</TableCell>
                    <TableCell><Link component="button" onClick={() => setSelected(b.key)} sx={mono}>{b.name}</Link></TableCell>
                    <TableCell><BasisChip basis={e.basis} /></TableCell>
                    <TableCell><Typography variant="body2">{e.detail ?? '—'}</Typography></TableCell>
                  </TableRow>
                )
              })}
            </TableBody>
          </Table>
        )}
      </Paper>
    </Stack>
  )
}

// ================================================================== impact analysis

type ImpactKind = 'version' | 'discovered' | 'spec'

export function ImpactPage() {
  const [f, set] = useFilters({ kind: 'version' as string, id: '', scan: '' })
  const kind = (['version', 'discovered', 'spec'].includes(f.kind) ? f.kind : 'version') as ImpactKind
  const report = useQuery({
    queryKey: lineageKeys.impact(kind, f.id),
    queryFn: () => (kind === 'version' ? lineageApi.canonicalVersion(f.id) : kind === 'discovered' ? lineageApi.discoveredChange(f.id) : lineageApi.specChange(f.id)),
    enabled: !!f.id,
  })
  return (
    <>
      <IntelHeader title="Impact analysis"
        subtitle="What a change touches and how badly, judged for each endpoint in its direction: tightening breaks what clients send, loosening or removing breaks what they read." />
      <Box sx={{ p: 3 }}>
        <Stack spacing={2}>
          <Tabs value={kind} onChange={(_, k) => set({ kind: k, id: '', scan: '' })}>
            <Tab value="version" label="Canonical version" />
            <Tab value="discovered" label="Repository change" />
            <Tab value="spec" label="Specification change" />
          </Tabs>
          {kind === 'version' && <VersionPicker value={f.id} onPick={(id) => set({ id })} />}
          {kind === 'discovered' && <ScanChangePicker scan={f.scan} value={f.id} onScan={(scan) => set({ scan, id: '' })} onPick={(id) => set({ id })} />}
          {kind === 'spec' && <SpecChangePicker value={f.id} onPick={(id) => set({ id })} />}
          <ErrorSummary error={report.error} />
          {report.isLoading && <LinearProgress />}
          {report.data && <ImpactReportView r={report.data} />}
        </Stack>
      </Box>
    </>
  )
}

function VersionPicker({ value, onPick }: { value: string; onPick: (id: string) => void }) {
  const versions = useQuery({ queryKey: registryKeys.versions(), queryFn: () => registry.versions() })
  const order = { SUBMITTED: 0, DRAFT: 1, REJECTED: 2, APPROVED: 3, SUPERSEDED: 4 }
  const options = [...(versions.data ?? [])].sort((a, b) => order[a.status] - order[b.status] || a.name.localeCompare(b.name))
  return (
    <Autocomplete size="small" sx={{ maxWidth: 560 }} options={options} value={options.find((o) => o.id === value) ?? null}
      groupBy={(o) => VERSION_STATUS_LABEL[o.status]} getOptionLabel={(o) => `${o.name} v${o.version} (${o.kind === 'FIELD' ? 'field' : 'object'})`}
      onChange={(_, o) => o && onPick(o.id)} renderInput={(p) => <TextField {...p} label="Canonical version" helperText="Compared with the approved version before it" />} />
  )
}

function ScanChangePicker({ scan, value, onScan, onPick }: { scan: string; value: string; onScan: (id: string) => void; onPick: (id: string) => void }) {
  const scans = useQuery({ queryKey: intelKeys.scans(), queryFn: () => intel.scans() })
  const changes = useQuery({ queryKey: lineageKeys.scanChanges(scan), queryFn: () => lineageApi.scanChanges(scan), enabled: !!scan })
  const options = scans.data ?? []
  return (
    <Stack spacing={1.5}>
      <Autocomplete size="small" sx={{ maxWidth: 560 }} options={options} value={options.find((o) => o.id === scan) ?? null}
        getOptionLabel={(o) => `${o.repositoryName ?? '?'} · ${when(o.requestedAt)} · ${o.status.toLowerCase()}`}
        onChange={(_, o) => o && onScan(o.id)} renderInput={(p) => <TextField {...p} label="Scan" />} />
      <ErrorSummary error={changes.error} />
      {changes.data && (changes.data.length === 0
        ? <Typography variant="body2" color="text.secondary">This scan found no changes.</Typography>
        : (
          <Paper variant="outlined" sx={{ maxHeight: 320, overflow: 'auto' }}>
            <Table size="small" stickyHeader aria-label="Changes the scan found">
              <TableHead><TableRow><TableCell>Change</TableCell><TableCell>Kind</TableCell><TableCell>On its own</TableCell><TableCell>Canonical mappings</TableCell></TableRow></TableHead>
              <TableBody>
                {changes.data.map((c) => (
                  <TableRow key={c.id} hover selected={c.id === value} onClick={() => onPick(c.id)} sx={{ cursor: 'pointer' }}>
                    <TableCell><Link component="button" onClick={() => onPick(c.id)} sx={{ textAlign: 'left' }}>{c.summary}</Link></TableCell>
                    <TableCell>{c.subjectType.toLowerCase()} {c.changeType.toLowerCase()}</TableCell>
                    <TableCell><LevelChip level={c.level} /></TableCell>
                    <TableCell>{c.canonicalMappings}</TableCell>
                  </TableRow>
                ))}
              </TableBody>
            </Table>
          </Paper>
        ))}
    </Stack>
  )
}

function SpecChangePicker({ value, onPick }: { value: string; onPick: (id: string) => void }) {
  const changes = useQuery({ queryKey: ['changes', 'all'], queryFn: () => api.changes('all') })
  const options = (changes.data ?? []).filter((c) => c.kind === 'UPDATE')
  return (
    <Autocomplete size="small" sx={{ maxWidth: 560 }} options={options} value={options.find((o) => o.id === value) ?? null}
      getOptionLabel={(o) => `${o.projectName}: ${o.title ?? 'Change'} (${o.status.toLowerCase()})`}
      onChange={(_, o) => o && onPick(o.id)} renderInput={(p) => <TextField {...p} label="Change request" helperText="Compared with the live project" />} />
  )
}

function ChangeTable({ changes, label }: { changes: ContractChange[]; label: string }) {
  if (changes.length === 0) return <Typography variant="body2" color="text.secondary">No contract difference.</Typography>
  return (
    <Table size="small" aria-label={label}>
      <TableHead>
        <TableRow><TableCell>Property</TableCell><TableCell>What</TableCell><TableCell>Before → after</TableCell>
          <TableCell>As request</TableCell><TableCell>As response</TableCell><TableCell>Why</TableCell></TableRow>
      </TableHead>
      <TableBody>
        {changes.map((c, i) => (
          <TableRow key={i}>
            <TableCell sx={mono}>{c.property}</TableCell>
            <TableCell>{c.aspect}</TableCell>
            <TableCell sx={{ ...mono, maxWidth: 260, wordBreak: 'break-word' }}>{c.before ?? '—'} → {c.after ?? '—'}</TableCell>
            <TableCell><LevelChip level={c.request} /></TableCell>
            <TableCell><LevelChip level={c.response} /></TableCell>
            <TableCell><Typography variant="body2">{c.reason}</Typography></TableCell>
          </TableRow>
        ))}
      </TableBody>
    </Table>
  )
}

function itemLink(i: ImpactItem): string | null {
  if (!i.id) return null
  switch (i.kind) {
    case 'REPOSITORY': return `/intel/repositories/${i.id}`
    case 'DISCOVERED_OBJECT': return `/intel/objects/${i.id}`
    case 'DISCOVERED_FIELD': return `/intel/fields/${i.id}`
    case 'CANONICAL_FIELD': return `/intel/registry/fields/${i.id}`
    case 'CANONICAL_OBJECT': return `/intel/registry/objects/${i.id}`
    case 'PROJECT_FIELD': return i.projectId ? `/projects/${i.projectId}/fields` : null
    case 'SPEC_OBJECT': return i.projectId ? `/projects/${i.projectId}/payloads/${i.id}` : null
    default: return null
  }
}

const ITEM_KIND: Record<string, string> = {
  REPOSITORY: 'Repository', DISCOVERED_OBJECT: 'Discovered object', DISCOVERED_FIELD: 'Discovered field', CANONICAL_FIELD: 'Canonical field',
  CANONICAL_OBJECT: 'Canonical object', PROJECT_FIELD: 'Project field inventory', SPEC_OBJECT: 'Specification object',
}

function Affected({ title, items }: { title: string; items: ImpactItem[] }) {
  return (
    <Paper variant="outlined" sx={{ p: 2, flex: 1, minWidth: 260 }} component="section" aria-label={title}>
      <Typography variant="subtitle2" sx={{ mb: 1 }}>{title} ({items.length})</Typography>
      {items.length === 0 ? <Typography variant="body2" color="text.secondary">None.</Typography> : (
        <Stack spacing={1}>
          {items.map((i) => {
            const to = itemLink(i)
            return (
              <Box key={`${i.kind}-${i.id ?? i.name}`}>
                <Stack direction="row" spacing={1} sx={{ alignItems: 'center', flexWrap: 'wrap' }}>
                  {to ? <Link component={RouterLink} to={to} sx={mono}>{i.name}</Link> : <Box sx={mono}>{i.name}</Box>}
                  <Typography variant="caption" color="text.secondary">{ITEM_KIND[i.kind] ?? i.kind}</Typography>
                  {i.level && <LevelChip level={i.level} />}
                </Stack>
                {i.detail && <Typography variant="body2" color="text.secondary">{i.detail}</Typography>}
                {i.why && <Typography variant="caption" color="text.secondary">{i.why}</Typography>}
              </Box>
            )
          })}
        </Stack>
      )}
    </Paper>
  )
}

export function ImpactReportView({ r }: { r: ImpactReport }) {
  return (
    <Stack spacing={2}>
      <Paper variant="outlined" sx={{ p: 2 }} component="section" aria-label="Verdict">
        <Stack direction={{ xs: 'column', md: 'row' }} spacing={2} sx={{ alignItems: { md: 'center' } }}>
          <Box sx={{ flex: 1 }}>
            <Typography variant="subtitle1" sx={{ ...mono, fontWeight: 600 }}>{r.subject.name}</Typography>
            <Typography variant="body2" color="text.secondary">{r.subject.description}</Typography>
          </Box>
          <LevelChip level={r.overall} prefix="Overall" />
          <LevelChip level={r.asRequest} prefix="As request" />
          <LevelChip level={r.asResponse} prefix="As response" />
        </Stack>
        {r.notes.length > 0 && <Box component="ul" sx={{ m: 0, mt: 1, pl: 2.5 }}>{r.notes.map((n) => <li key={n}><Typography variant="body2">{n}</Typography></li>)}</Box>}
      </Paper>

      <Paper variant="outlined" component="section" aria-label="Affected endpoints">
        <Typography variant="subtitle2" sx={{ p: 2, pb: 1 }}>Endpoints ({r.endpoints.length})</Typography>
        {r.endpoints.length === 0 ? <Typography variant="body2" color="text.secondary" sx={{ px: 2, pb: 2 }}>No endpoint uses what changed.</Typography> : (
          <Box sx={{ overflowX: 'auto' }}>
            <Table size="small" aria-label="Endpoints">
              <TableHead><TableRow><TableCell>Endpoint</TableCell><TableCell>Specification</TableCell><TableCell>Uses it as</TableCell>
                <TableCell>Verdict</TableCell><TableCell>Why</TableCell></TableRow></TableHead>
              <TableBody>
                {r.endpoints.map((e) => (
                  <TableRow key={`${e.endpointId}-${e.direction}-${e.place}-${e.via}`}>
                    <TableCell>
                      <Link component={RouterLink} to={`/projects/${e.projectId}/endpoints/${e.endpointId}`} sx={mono}>{e.name}</Link>
                      <Typography variant="caption" color="text.secondary" sx={{ display: 'block', ...mono }}>{e.route}</Typography>
                    </TableCell>
                    <TableCell>{e.projectName}{e.workingCopy ? ' (working copy)' : ''}</TableCell>
                    <TableCell>
                      {e.direction === 'REQUEST' ? 'Request' : 'Response'} · {e.place}
                      {e.via && <Typography variant="caption" color="text.secondary" sx={{ display: 'block' }}>via {e.via}</Typography>}
                    </TableCell>
                    <TableCell><LevelChip level={e.level} /></TableCell>
                    <TableCell>{e.reasons.map((x) => <Typography key={x} variant="body2">{x}</Typography>)}</TableCell>
                  </TableRow>
                ))}
              </TableBody>
            </Table>
          </Box>
        )}
      </Paper>

      {(r.changes.length > 0 || r.comparisons.length === 0) && (
        <Paper variant="outlined" sx={{ overflowX: 'auto' }} component="section" aria-label="What changed">
          <Typography variant="subtitle2" sx={{ p: 2, pb: 1 }}>What changed</Typography>
          <ChangeTable changes={r.changes} label="Changes" />
        </Paper>
      )}
      {r.comparisons.map((c) => (
        <Paper key={c.title} variant="outlined" sx={{ overflowX: 'auto' }} component="section" aria-label={c.title}>
          <Stack direction="row" spacing={1} sx={{ p: 2, pb: 1, alignItems: 'center', flexWrap: 'wrap' }}>
            <Typography variant="subtitle2" sx={{ flex: 1 }}>{c.title}</Typography>
            <LevelChip level={c.asRequest} prefix="As request" />
            <LevelChip level={c.asResponse} prefix="As response" />
          </Stack>
          <ChangeTable changes={c.changes} label={c.title} />
        </Paper>
      ))}

      {r.specifications.length > 0 && (
        <Paper variant="outlined" sx={{ p: 2 }} component="section" aria-label="Affected specifications">
          <Typography variant="subtitle2" sx={{ mb: 1 }}>Specifications ({r.specifications.length})</Typography>
          <Stack spacing={0.5}>
            {r.specifications.map((s) => (
              <Stack key={s.projectId} direction="row" spacing={1} sx={{ alignItems: 'center', flexWrap: 'wrap' }}>
                <Link component={RouterLink} to={`/projects/${s.projectId}`}>{s.projectName}</Link>
                {s.workingCopy && <Chip size="small" variant="outlined" label="working copy" />}
                <Typography variant="body2" color="text.secondary">{s.objects.join(', ')} · {s.endpoints} endpoint(s)</Typography>
                <LevelChip level={s.level} />
              </Stack>
            ))}
          </Stack>
        </Paper>
      )}
      <Stack direction={{ xs: 'column', lg: 'row' }} spacing={2}>
        <Affected title="Objects" items={r.objects} />
        <Affected title="Fields" items={r.fields} />
        <Affected title="Repositories" items={r.repositories} />
      </Stack>
    </Stack>
  )
}

// ================================================================== dashboard

function Tile({ label, value, sub, to }: { label: string; value: number | string; sub?: string; to?: string }) {
  const body = (
    <>
      <Typography variant="body2" color="text.secondary">{label}</Typography>
      <Typography sx={{ fontSize: 28, fontWeight: 600, lineHeight: 1.2, fontVariantNumeric: 'tabular-nums' }}>{value}</Typography>
      {sub && <Typography variant="caption" color="text.secondary">{sub}</Typography>}
    </>
  )
  return (
    <Paper variant="outlined" sx={{ p: 2, minWidth: 0 }} role="group" aria-label={label}>
      {to ? <Link component={RouterLink} to={to} underline="none" color="inherit" sx={{ display: 'block' }}>{body}</Link> : body}
    </Paper>
  )
}

function Section({ title, children }: { title: string; children: React.ReactNode }) {
  return (
    <Box component="section" aria-label={title}>
      <Typography variant="subtitle1" sx={{ fontWeight: 600, mb: 1 }}>{title}</Typography>
      {children}
    </Box>
  )
}

const tiles = { display: 'grid', gridTemplateColumns: 'repeat(auto-fill, minmax(170px, 1fr))', gap: 1.5 }
const pct = (a: number, b: number) => (b === 0 ? '—' : `${Math.round((a / b) * 100)}%`)

/** A single bar of coverage: approved (solid) then proposed (light), on a recessive track, with the numbers in text beside it. */
function CoverageBar({ approved, proposed, total }: { approved: number; proposed: number; total: number }) {
  const a = total ? (approved / total) * 100 : 0
  const p = total ? (proposed / total) * 100 : 0
  return (
    <Tooltip title={`${approved} approved, ${proposed} proposed of ${total} fields`}>
      <Box sx={{ display: 'flex', height: 10, borderRadius: 1, bgcolor: 'action.hover', overflow: 'hidden', gap: '2px', minWidth: 120 }}
        role="img" aria-label={`${approved} approved and ${proposed} proposed of ${total} fields`}>
        {a > 0 && <Box sx={{ width: `${a}%`, bgcolor: 'primary.main' }} />}
        {p > 0 && <Box sx={{ width: `${p}%`, bgcolor: 'primary.light', opacity: 0.6 }} />}
      </Box>
    </Tooltip>
  )
}

export function DashboardPage() {
  const dash = useQuery({ queryKey: lineageKeys.dashboard, queryFn: lineageApi.dashboard })
  const d = dash.data
  return (
    <>
      <IntelHeader title="Dashboard" subtitle={d ? `Counted from the database at ${when(d.at)}` : 'Repository intelligence and standardization at a glance'}
        actions={<Button onClick={() => dash.refetch()} disabled={dash.isFetching}>Refresh</Button>} />
      <Box sx={{ p: 3 }}>
        <ErrorSummary error={dash.error} />
        {dash.isLoading && <LinearProgress />}
        {d && (
          <Stack spacing={3}>
            <Section title="Repositories">
              <Box sx={tiles}>
                <Tile label="Repositories" value={d.repositories.repositories} to="/intel/repositories" />
                <Tile label="Successful scans" value={d.repositories.succeeded} sub={d.repositories.partial ? `${d.repositories.partial} partial` : undefined} to="/intel/scans" />
                <Tile label="Failed scans" value={d.repositories.failed} sub={d.repositories.running ? `${d.repositories.running} running` : undefined} to="/intel/scans" />
                <Tile label="Discovered objects" value={d.repositories.objects} to="/intel/objects" />
                <Tile label="Discovered fields" value={d.repositories.fields} to="/intel/fields" />
              </Box>
              <Stack direction={{ xs: 'column', lg: 'row' }} spacing={2} sx={{ mt: 2 }}>
                <Paper variant="outlined" sx={{ p: 2, flex: 1 }}>
                  <Typography variant="subtitle2" sx={{ mb: 1 }}>Objects by technology</Typography>
                  {d.repositories.technologies.length === 0 ? <Typography variant="body2" color="text.secondary">Nothing discovered yet.</Typography> : (
                    <Table size="small" aria-label="Objects by technology">
                      <TableBody>
                        {d.repositories.technologies.map((t) => (
                          <TableRow key={t.key}><TableCell>{t.key}</TableCell><TableCell align="right" sx={{ fontVariantNumeric: 'tabular-nums' }}>{t.count}</TableCell></TableRow>
                        ))}
                      </TableBody>
                    </Table>
                  )}
                  {d.repositories.files.length > 0 && (
                    <Typography variant="caption" color="text.secondary" sx={{ display: 'block', mt: 1 }}>
                      Files: {d.repositories.files.map((f) => `${f.count} ${f.key.toLowerCase()}`).join(', ')}
                    </Typography>
                  )}
                </Paper>
                <Paper variant="outlined" sx={{ p: 2, flex: 2, overflowX: 'auto' }}>
                  <Typography variant="subtitle2" sx={{ mb: 1 }}>Recent scans</Typography>
                  {d.repositories.recent.length === 0 ? <Typography variant="body2" color="text.secondary">No scans yet.</Typography> : (
                    <Table size="small" aria-label="Recent scans">
                      <TableHead><TableRow><TableCell>Repository</TableCell><TableCell>Status</TableCell><TableCell>Requested</TableCell>
                        <TableCell align="right">Objects</TableCell><TableCell align="right">Fields</TableCell><TableCell align="right">Changes</TableCell></TableRow></TableHead>
                      <TableBody>
                        {d.repositories.recent.map((s) => (
                          <TableRow key={s.id}>
                            <TableCell><Link component={RouterLink} to={`/intel/scans/${s.id}`}>{s.repositoryName}</Link></TableCell>
                            <TableCell><StatusChip status={s.status as ScanStatus} /></TableCell>
                            <TableCell>{when(s.requestedAt)}</TableCell>
                            <TableCell align="right">{s.objectsFound}</TableCell>
                            <TableCell align="right">{s.fieldsFound}</TableCell>
                            <TableCell align="right">
                              {s.changes > 0 ? <Link component={RouterLink} to={`/intel/impact?kind=discovered&scan=${s.id}`}>{s.changes}</Link> : 0}
                            </TableCell>
                          </TableRow>
                        ))}
                      </TableBody>
                    </Table>
                  )}
                </Paper>
              </Stack>
            </Section>

            <Section title="Standardization">
              <Box sx={tiles}>
                <Tile label="Canonical objects" value={d.standardization.approvedObjects} sub={`approved, of ${d.standardization.canonicalObjects}`} to="/intel/registry/objects" />
                <Tile label="Canonical fields" value={d.standardization.approvedFields} sub={`approved, of ${d.standardization.canonicalFields}`} to="/intel/registry/fields" />
                <Tile label="Duplicate candidates" value={d.standardization.fieldDuplicates + d.standardization.objectDuplicates}
                  sub={`${d.standardization.fieldDuplicates} field pairs, ${d.standardization.objectDuplicates} object pairs`} to="/intel/analysis/duplicates" />
                <Tile label="Pending reviews" value={d.standardization.pendingReviews}
                  sub={`${d.standardization.submittedVersions} versions, ${d.standardization.proposedMappings} mappings, ${d.standardization.openFieldCandidates + d.standardization.openObjectCandidates} candidates`}
                  to="/intel/approvals" />
                <Tile label="Field coverage" value={pct(d.standardization.mappedFieldsApproved, d.repositories.fields)}
                  sub={`${d.standardization.mappedFieldsApproved} of ${d.repositories.fields} fields mapped and approved`} />
                <Tile label="Object coverage" value={pct(d.standardization.mappedObjectsApproved, d.repositories.objects)}
                  sub={`${d.standardization.mappedObjectsApproved} of ${d.repositories.objects} objects mapped and approved`} />
              </Box>
              <Paper variant="outlined" sx={{ mt: 2, overflowX: 'auto' }}>
                <Stack direction="row" spacing={2} sx={{ p: 2, pb: 1, alignItems: 'center', flexWrap: 'wrap' }}>
                  <Typography variant="subtitle2" sx={{ flex: 1 }}>Coverage by repository</Typography>
                  <Stack direction="row" spacing={0.75} sx={{ alignItems: 'center' }}>
                    <Box sx={{ width: 12, height: 12, borderRadius: 0.5, bgcolor: 'primary.main' }} /><Typography variant="caption">Approved mapping</Typography>
                  </Stack>
                  <Stack direction="row" spacing={0.75} sx={{ alignItems: 'center' }}>
                    <Box sx={{ width: 12, height: 12, borderRadius: 0.5, bgcolor: 'primary.light', opacity: 0.6 }} /><Typography variant="caption">Proposed only</Typography>
                  </Stack>
                </Stack>
                <Table size="small" aria-label="Coverage by repository">
                  <TableHead><TableRow><TableCell>Repository</TableCell><TableCell>Last scan</TableCell><TableCell align="right">Objects</TableCell>
                    <TableCell align="right">Fields</TableCell><TableCell sx={{ width: '30%' }}>Fields mapped</TableCell><TableCell align="right">Approved</TableCell></TableRow></TableHead>
                  <TableBody>
                    {d.standardization.coverage.map((c) => (
                      <TableRow key={c.id}>
                        <TableCell><Link component={RouterLink} to={`/intel/repositories/${c.id}`}>{c.name}</Link></TableCell>
                        <TableCell><StatusChip status={c.lastScanStatus as ScanStatus} /></TableCell>
                        <TableCell align="right">{c.objects}</TableCell>
                        <TableCell align="right">{c.fields}</TableCell>
                        <TableCell><CoverageBar approved={c.fieldsApproved} proposed={c.fieldsProposed} total={c.fields} /></TableCell>
                        <TableCell align="right" sx={{ fontVariantNumeric: 'tabular-nums' }}>
                          {pct(c.fieldsApproved, c.fields)}{c.fieldsProposed ? ` (+${pct(c.fieldsProposed, c.fields)} proposed)` : ''}
                        </TableCell>
                      </TableRow>
                    ))}
                  </TableBody>
                </Table>
              </Paper>
            </Section>

            <Section title="Reuse">
              <Box sx={tiles}>
                <Tile label="Reused canonical objects" value={d.reuse.reusedObjects} sub={`of ${d.standardization.approvedObjects} approved`} />
                <Tile label="Specifications using them" value={d.reuse.specifications} sub={`of ${d.reuse.totalSpecifications} projects`} to="/" />
                <Tile label="Unused canonical objects" value={d.reuse.unusedCount} sub="approved, in no project" />
              </Box>
              <Stack direction={{ xs: 'column', md: 'row' }} spacing={2} sx={{ mt: 2 }}>
                <Paper variant="outlined" sx={{ p: 2, flex: 1 }}>
                  <Typography variant="subtitle2" sx={{ mb: 1 }}>Most reused</Typography>
                  {d.reuse.mostReused.length === 0 ? <Typography variant="body2" color="text.secondary">No project uses a canonical object yet.</Typography> : (
                    <Table size="small" aria-label="Most reused canonical objects">
                      <TableHead><TableRow><TableCell>Canonical object</TableCell><TableCell align="right">Projects</TableCell><TableCell align="right">Copies</TableCell></TableRow></TableHead>
                      <TableBody>
                        {d.reuse.mostReused.map((m) => (
                          <TableRow key={m.id}>
                            <TableCell><Link component={RouterLink} to={`/intel/registry/objects/${m.id}`} sx={mono}>{m.name}</Link></TableCell>
                            <TableCell align="right">{m.projects}</TableCell>
                            <TableCell align="right">{m.copies}</TableCell>
                          </TableRow>
                        ))}
                      </TableBody>
                    </Table>
                  )}
                </Paper>
                <Paper variant="outlined" sx={{ p: 2, flex: 1 }}>
                  <Typography variant="subtitle2" sx={{ mb: 1 }}>Unused</Typography>
                  {d.reuse.unused.length === 0 ? <Typography variant="body2" color="text.secondary">Every approved canonical object is in use.</Typography> : (
                    <Stack direction="row" spacing={1} sx={{ flexWrap: 'wrap', rowGap: 1 }}>
                      {d.reuse.unused.map((u) => (
                        <Chip key={u.id} component={RouterLink} to={`/intel/registry/objects/${u.id}`} clickable variant="outlined" label={u.name} />
                      ))}
                      {d.reuse.unusedCount > d.reuse.unused.length && (
                        <Typography variant="body2" color="text.secondary">and {d.reuse.unusedCount - d.reuse.unused.length} more</Typography>
                      )}
                    </Stack>
                  )}
                </Paper>
              </Stack>
            </Section>
          </Stack>
        )}
      </Box>
    </>
  )
}

