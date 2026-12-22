import { useState } from 'react'
import { Link as RouterLink, useNavigate, useParams, useSearchParams } from 'react-router'
import { useQuery } from '@tanstack/react-query'
import {
  Alert, Box, Chip, FormControlLabel, Link, MenuItem, Paper, Stack, Switch, Tab, Table, TableBody, TableCell, TableHead, TablePagination,
  TableRow, TableSortLabel, Tabs, TextField, Tooltip, Typography,
} from '@mui/material'
import { intel, intelKeys, type FieldView, type ObjectFilter, type FieldFilter } from '../../api/intel'
import { lineageLink } from '../../api/lineage'
import { ErrorSummary } from '../../components/ErrorSummary'
import { IntelHeader } from './IntelLayout'
import { DraftFieldButton } from './DraftFieldButton'
import { Changes } from './ScansPage'
import { DomainChip, LineageTrail, mono, shortCommit } from './parts'

const TECHNOLOGIES = [['', 'Any'], ['JAVA', 'Java'], ['OPENAPI', 'OpenAPI 3'], ['SWAGGER', 'Swagger 2'], ['JSON_SCHEMA', 'JSON Schema']]
const TYPES = ['STRING', 'INTEGER', 'LONG', 'DECIMAL', 'NUMBER', 'BOOLEAN', 'DATE', 'DATE_TIME', 'TIME', 'UUID', 'BINARY', 'ENUM', 'OBJECT',
  'ARRAY', 'MAP', 'UNKNOWN']

/** Filters kept in the address, so a filtered list can be linked to and shared. */
export function useFilters<T extends Record<string, unknown>>(defaults: T) {
  const [params, setParams] = useSearchParams()
  const value = { ...defaults } as T
  for (const k of Object.keys(defaults)) {
    const v = params.get(k)
    if (v !== null) (value as Record<string, unknown>)[k] = typeof defaults[k] === 'number' ? Number(v) : typeof defaults[k] === 'boolean' ? v === 'true' : v
  }
  const set = (patch: Partial<T>) => {
    const next = new URLSearchParams(params)
    const resetPage = !('page' in patch)
    for (const [k, v] of Object.entries(patch)) {
      if (v === undefined || v === '' || v === defaults[k]) next.delete(k)
      else next.set(k, String(v))
    }
    if (resetPage) next.delete('page')
    setParams(next, { replace: true })
  }
  return [value, set] as const
}

export function useRepositoryOptions() {
  return useQuery({ queryKey: ['intel', 'repositories'], queryFn: intel.repositories }).data ?? []
}

export function SortHead({ id, label, sort, desc, onSort, align }: {
  id: string; label: string; sort: string; desc: boolean; onSort: (id: string, desc: boolean) => void; align?: 'right'
}) {
  return (
    <TableCell align={align} sortDirection={sort === id ? (desc ? 'desc' : 'asc') : false}>
      <TableSortLabel active={sort === id} direction={sort === id && desc ? 'desc' : 'asc'} onClick={() => onSort(id, sort === id ? !desc : false)}>
        {label}
      </TableSortLabel>
    </TableCell>
  )
}

// ================================================================== discovered objects

export function DiscoveredObjectsPage() {
  const navigate = useNavigate()
  const repos = useRepositoryOptions()
  const [f, set] = useFilters({ q: '', repositoryId: '', technology: '', domain: '', includeRemoved: false, page: 0, size: 50, sort: 'name', desc: false })
  const filter: ObjectFilter = { ...f, q: f.q || undefined, repositoryId: f.repositoryId || undefined, technology: f.technology || undefined,
    domain: f.domain || undefined }
  const objects = useQuery({ queryKey: intelKeys.objects(filter), queryFn: () => intel.objects(filter), placeholderData: (prev) => prev })
  const onSort = (sort: string, desc: boolean) => set({ sort, desc })
  return (
    <>
      <IntelHeader title="Discovered objects"
        subtitle="Objects as the repositories define them: Java classes, records and enums, OpenAPI schemas, JSON Schema definitions. Never changed by standardization." />
      <Box sx={{ p: 3 }}>
        <Stack direction="row" spacing={1.5} sx={{ mb: 2, flexWrap: 'wrap', rowGap: 1.5 }}>
          <TextField size="small" label="Search" placeholder="a name, a package, a description" value={f.q} onChange={(e) => set({ q: e.target.value })}
            sx={{ width: 280 }} />
          <TextField select size="small" label="Repository" value={f.repositoryId} onChange={(e) => set({ repositoryId: e.target.value })} sx={{ width: 220 }}
            slotProps={{ select: { displayEmpty: true }, inputLabel: { shrink: true } }}>
            <MenuItem value="">All</MenuItem>
            {repos.map((r) => <MenuItem key={r.id} value={r.id}>{r.name}</MenuItem>)}
          </TextField>
          <TextField select size="small" label="Technology" value={f.technology} onChange={(e) => set({ technology: e.target.value })} sx={{ width: 160 }}
            slotProps={{ select: { displayEmpty: true }, inputLabel: { shrink: true } }}>
            {TECHNOLOGIES.map(([v, l]) => <MenuItem key={v} value={v}>{l}</MenuItem>)}
          </TextField>
          <TextField size="small" label="Business domain" value={f.domain} onChange={(e) => set({ domain: e.target.value })} sx={{ width: 170 }} />
          <FormControlLabel control={<Switch checked={f.includeRemoved} onChange={(e) => set({ includeRemoved: e.target.checked })} />} label="Include removed" />
        </Stack>
        <ErrorSummary error={objects.error} />
        {objects.data && objects.data.total === 0 && <Alert severity="info">Nothing matches. Scan a repository on the Repositories page.</Alert>}
        {objects.data && objects.data.total > 0 && (
          <Paper variant="outlined" sx={{ overflowX: 'auto' }}>
            <Table size="small" aria-label="Discovered objects">
              <TableHead>
                <TableRow>
                  <SortHead id="name" label="Object" sort={f.sort} desc={f.desc} onSort={onSort} />
                  <SortHead id="objectType" label="Type" sort={f.sort} desc={f.desc} onSort={onSort} />
                  <TableCell>Repository and file</TableCell>
                  <SortHead id="businessDomain" label="Domain" sort={f.sort} desc={f.desc} onSort={onSort} />
                  <TableCell align="right">Fields</TableCell>
                </TableRow>
              </TableHead>
              <TableBody>
                {objects.data.items.map((o) => (
                  <TableRow key={o.id} hover onClick={() => navigate(`/intel/objects/${o.id}`)} sx={{ cursor: 'pointer', opacity: o.removed ? 0.55 : 1 }}>
                    <TableCell>
                      <Typography variant="body2" sx={{ fontWeight: 600 }}>{o.name}{o.removed && <Chip size="small" label="removed" sx={{ ml: 1 }} />}</Typography>
                      <Typography variant="caption" color="text.secondary" sx={mono}>{o.qualifiedName !== o.name ? o.qualifiedName : o.namespace}</Typography>
                    </TableCell>
                    <TableCell><Chip size="small" variant="outlined" label={o.objectType.toLowerCase().replace(/_/g, ' ')} /></TableCell>
                    <TableCell>
                      <Typography variant="body2">{o.repositoryName}</Typography>
                      <Typography variant="caption" color="text.secondary" sx={mono}>{o.path}</Typography>
                    </TableCell>
                    <TableCell><DomainChip domain={o.businessDomain} source={o.domainSource} /></TableCell>
                    <TableCell align="right">{o.fields}</TableCell>
                  </TableRow>
                ))}
              </TableBody>
            </Table>
            <TablePagination component="div" count={objects.data.total} page={f.page} rowsPerPage={f.size}
              onPageChange={(_, page) => set({ page })} onRowsPerPageChange={(e) => set({ size: Number(e.target.value), page: 0 })}
              rowsPerPageOptions={[25, 50, 100, 200]} />
          </Paper>
        )}
      </Box>
    </>
  )
}

// ================================================================== one object

export function DiscoveredObjectPage() {
  const { objectId } = useParams()
  const [tab, setTab] = useState<'fields' | 'relationships' | 'source' | 'facts' | 'history'>('fields')
  const detail = useQuery({ queryKey: intelKeys.object(objectId!), queryFn: () => intel.object(objectId!) })
  const source = useQuery({ queryKey: ['intel', 'source', objectId], queryFn: () => intel.source(objectId!), enabled: tab === 'source' })
  const d = detail.data
  return (
    <>
      <IntelHeader title={d?.object.name ?? 'Object'} subtitle={d ? `${d.object.objectType.toLowerCase().replace(/_/g, ' ')} · ${d.object.qualifiedName}` : undefined}
        actions={<Stack direction="row" spacing={2}><Link component={RouterLink} to={lineageLink('DISCOVERED_OBJECT', objectId!)}>Lineage</Link><Link component={RouterLink} to="/intel/objects">All objects</Link></Stack>} />
      <Box sx={{ p: 3 }}>
        <ErrorSummary error={detail.error} />
        {d && (
          <Stack spacing={2}>
            <LineageTrail lineage={d.lineage} />
            {d.object.removed && <Alert severity="warning">The last scan no longer found this object. Its history is below.</Alert>}
            {d.description && <Typography variant="body1">{d.description}</Typography>}
            <Stack direction="row" spacing={2} sx={{ flexWrap: 'wrap', rowGap: 1, alignItems: 'center' }}>
              <DomainChip domain={d.object.businessDomain} source={d.object.domainSource} />
              {d.parentName && <Typography variant="body2">Extends <b>{d.parentName}</b></Typography>}
              {d.enclosingName && <Typography variant="body2">Inside <b>{d.enclosingName}</b></Typography>}
              {d.sourceCommit && <Typography variant="body2" sx={mono}>commit {shortCommit(d.sourceCommit)}</Typography>}
              {d.artifact?.message && <Typography variant="caption" color="text.secondary">{d.artifact.message}</Typography>}
            </Stack>
            <Tabs value={tab} onChange={(_, t) => setTab(t)} variant="scrollable">
              <Tab value="fields" label={`Fields (${d.fields.filter((x) => !x.removed).length})`} />
              <Tab value="relationships" label={`Relationships (${d.outgoing.length + d.incoming.length})`} />
              <Tab value="source" label="Source" />
              <Tab value="facts" label="Facts and inferences" />
              <Tab value="history" label={`History (${d.history.length})`} />
            </Tabs>
            {tab === 'fields' && <FieldTable fields={d.fields} />}
            {tab === 'relationships' && (
              <Stack spacing={2}>
                <RelTable title="From this object" rows={d.outgoing.map((r) => ({ ...r, otherId: r.toObjectId, other: r.toName }))} />
                <RelTable title="To this object" rows={d.incoming.map((r) => ({ ...r, otherId: r.fromObjectId, other: r.fromName ?? '' }))} />
              </Stack>
            )}
            {tab === 'source' && (
              <Box>
                {source.data?.note && <Alert severity={source.data.available ? 'warning' : 'info'} sx={{ mb: 1 }}>{source.data.note}</Alert>}
                {source.data && <Code text={source.data.content ?? ''} from={source.data.available ? source.data.lineStart : null}
                  to={source.data.available ? source.data.lineEnd : null} path={source.data.path} />}
              </Box>
            )}
            {tab === 'facts' && (
              <Stack spacing={2}>
                <Alert severity="info">
                  <b>Facts</b> are what the source states. <b>Inferences</b> are what SpecForge concluded from it (for example, a business domain from a
                  package name). They are kept apart, and inferences are always marked.
                </Alert>
                <Typography variant="subtitle2">Facts</Typography>
                <Code text={JSON.stringify({ annotations: d.annotations, ...d.facts }, null, 2)} />
                <Typography variant="subtitle2">Inferences</Typography>
                <Code text={JSON.stringify(d.inferred, null, 2)} />
                <Typography variant="subtitle2">The definition as written</Typography>
                <Code text={d.definition ?? ''} />
              </Stack>
            )}
            {tab === 'history' && <Changes changes={d.history} title="Changes found by scans" />}
          </Stack>
        )}
      </Box>
    </>
  )
}

function constraintsText(f: FieldView) {
  const parts: string[] = []
  if (f.lengthMin != null || f.lengthMax != null) parts.push(`length ${f.lengthMin ?? 0}..${f.lengthMax ?? '∞'}`)
  if (f.precision != null) parts.push(`precision ${f.precision}${f.scale != null ? `, scale ${f.scale}` : ''}`)
  for (const [k, v] of Object.entries(f.constraints)) parts.push(typeof v === 'boolean' ? k : `${k} ${typeof v === 'string' ? v : JSON.stringify(v)}`)
  if (f.enumValues.length) parts.push(`one of ${f.enumValues.join(', ')}`)
  return parts.join(' · ')
}

function FieldTable({ fields }: { fields: FieldView[] }) {
  const navigate = useNavigate()
  if (!fields.length) return <Typography variant="body2" color="text.secondary">No fields (an enum lists its values under Facts).</Typography>
  return (
    <Paper variant="outlined" sx={{ overflowX: 'auto' }}>
      <Table size="small" aria-label="Fields">
        <TableHead>
          <TableRow>
            <TableCell>Field</TableCell><TableCell>Type</TableCell><TableCell>Required</TableCell><TableCell>Constraints</TableCell><TableCell>Description</TableCell>
          </TableRow>
        </TableHead>
        <TableBody>
          {fields.map((f) => (
            <TableRow key={f.id} hover onClick={() => navigate(`/intel/fields/${f.id}`)} sx={{ cursor: 'pointer', opacity: f.removed ? 0.5 : 1, verticalAlign: 'top' }}>
              <TableCell>
                <Typography variant="body2" sx={{ ...mono, fontWeight: 600 }}>{f.name}</Typography>
                {f.serializedName && f.serializedName !== f.name && <Typography variant="caption" sx={mono}>as "{f.serializedName}"</Typography>}
                {f.removed && <Chip size="small" label="removed" sx={{ ml: 1 }} />}
              </TableCell>
              <TableCell>
                <Chip size="small" label={f.normalizedType.toLowerCase() + (f.itemType ? ` of ${f.itemType.toLowerCase()}` : '')} />
                <Typography variant="caption" component="div" color="text.secondary" sx={mono}>{f.dataType}</Typography>
              </TableCell>
              <TableCell>
                {f.required ? 'required' : 'optional'}
                <Typography variant="caption" component="div" color="text.secondary">
                  {f.nullable == null ? 'nullability not stated' : f.nullable ? 'may be null' : 'never null'}
                </Typography>
              </TableCell>
              <TableCell sx={{ maxWidth: 320 }}><Typography variant="caption" sx={mono}>{constraintsText(f)}</Typography></TableCell>
              <TableCell sx={{ maxWidth: 320 }}><Typography variant="body2">{f.description}</Typography></TableCell>
            </TableRow>
          ))}
        </TableBody>
      </Table>
    </Paper>
  )
}

function RelTable({ title, rows }: { title: string; rows: { id: string; type: string; cardinality: string | null; viaField: string | null; otherId: string | null; other: string; resolved: boolean }[] }) {
  return (
    <Box>
      <Typography variant="subtitle2" gutterBottom>{title} ({rows.length})</Typography>
      {rows.length === 0 ? <Typography variant="body2" color="text.secondary">None.</Typography> : (
        <Paper variant="outlined">
          <Table size="small" aria-label={title}>
            <TableBody>
              {rows.map((r) => (
                <TableRow key={r.id}>
                  <TableCell sx={{ width: 150 }}><Chip size="small" label={r.type.toLowerCase().replace(/_/g, ' ')} /></TableCell>
                  <TableCell>
                    {r.otherId ? <Link component={RouterLink} to={`/intel/objects/${r.otherId}`}>{r.other}</Link> : (
                      <Tooltip title="This name doesn't match exactly one object of the repository, so it isn't linked (no guessing)">
                        <span>{r.other} <Typography component="span" variant="caption" color="text.secondary">(not resolved)</Typography></span>
                      </Tooltip>
                    )}
                  </TableCell>
                  <TableCell sx={mono}>{r.viaField ? `via ${r.viaField}` : ''}</TableCell>
                  <TableCell sx={{ width: 60 }}>{r.cardinality ?? ''}</TableCell>
                </TableRow>
              ))}
            </TableBody>
          </Table>
        </Paper>
      )}
    </Box>
  )
}

/** Source text with line numbers; the lines from..to are highlighted and scrolled into view. */
function Code({ text, from, to, path }: { text: string; from?: number | null; to?: number | null; path?: string }) {
  const lines = text.split('\n')
  return (
    <Paper variant="outlined" sx={{ overflow: 'auto', maxHeight: 560, bgcolor: 'grey.50' }}>
      {path && <Typography variant="caption" sx={{ ...mono, display: 'block', px: 1.5, py: 0.5, borderBottom: 1, borderColor: 'divider' }}>{path}</Typography>}
      <Box component="pre" sx={{ m: 0, py: 1, ...mono }}>
        {lines.map((l, i) => {
          const n = i + 1
          const on = from != null && n >= from && n <= (to ?? from)
          return (
            <Box key={i} ref={on && n === from ? (el: HTMLElement | null) => el?.scrollIntoView({ block: 'center' }) : undefined}
              sx={{ display: 'flex', bgcolor: on ? 'rgba(25,118,210,0.10)' : undefined }}>
              <Box component="span" sx={{ width: 48, textAlign: 'right', pr: 1.5, color: 'text.disabled', userSelect: 'none', flexShrink: 0 }}>{n}</Box>
              <Box component="span" sx={{ whiteSpace: 'pre' }}>{l}</Box>
            </Box>
          )
        })}
      </Box>
    </Paper>
  )
}

// ================================================================== discovered fields

export function DiscoveredFieldsPage() {
  const navigate = useNavigate()
  const repos = useRepositoryOptions()
  const [f, set] = useFilters({ q: '', repositoryId: '', type: '', required: '', includeRemoved: false, page: 0, size: 50, sort: 'name', desc: false })
  const filter: FieldFilter = { q: f.q || undefined, repositoryId: f.repositoryId || undefined, type: f.type || undefined,
    required: f.required === '' ? undefined : f.required === 'true', includeRemoved: f.includeRemoved, page: f.page, size: f.size, sort: f.sort, desc: f.desc }
  const fields = useQuery({ queryKey: intelKeys.fields(filter), queryFn: () => intel.fields(filter), placeholderData: (prev) => prev })
  const onSort = (sort: string, desc: boolean) => set({ sort, desc })
  return (
    <>
      <IntelHeader title="Discovered fields" subtitle="Every field of every discovered object, with its type, constraints and where it is defined." />
      <Box sx={{ p: 3 }}>
        <Stack direction="row" spacing={1.5} sx={{ mb: 2, flexWrap: 'wrap', rowGap: 1.5 }}>
          <TextField size="small" label="Search" placeholder="customerId, cust, phone…" value={f.q} onChange={(e) => set({ q: e.target.value })} sx={{ width: 260 }} />
          <TextField select size="small" label="Repository" value={f.repositoryId} onChange={(e) => set({ repositoryId: e.target.value })} sx={{ width: 220 }}
            slotProps={{ select: { displayEmpty: true }, inputLabel: { shrink: true } }}>
            <MenuItem value="">All</MenuItem>
            {repos.map((r) => <MenuItem key={r.id} value={r.id}>{r.name}</MenuItem>)}
          </TextField>
          <TextField select size="small" label="Type" value={f.type} onChange={(e) => set({ type: e.target.value })} sx={{ width: 150 }}
            slotProps={{ select: { displayEmpty: true }, inputLabel: { shrink: true } }}>
            <MenuItem value="">Any</MenuItem>
            {TYPES.map((t) => <MenuItem key={t} value={t}>{t.toLowerCase().replace('_', ' ')}</MenuItem>)}
          </TextField>
          <TextField select size="small" label="Required" value={f.required} onChange={(e) => set({ required: e.target.value })} sx={{ width: 130 }}
            slotProps={{ select: { displayEmpty: true }, inputLabel: { shrink: true } }}>
            <MenuItem value="">Either</MenuItem>
            <MenuItem value="true">Required</MenuItem>
            <MenuItem value="false">Optional</MenuItem>
          </TextField>
          <FormControlLabel control={<Switch checked={f.includeRemoved} onChange={(e) => set({ includeRemoved: e.target.checked })} />} label="Include removed" />
        </Stack>
        <ErrorSummary error={fields.error} />
        {fields.data && fields.data.total === 0 && <Alert severity="info">Nothing matches.</Alert>}
        {fields.data && fields.data.total > 0 && (
          <Paper variant="outlined" sx={{ overflowX: 'auto' }}>
            <Table size="small" aria-label="Discovered fields">
              <TableHead>
                <TableRow>
                  <SortHead id="name" label="Field" sort={f.sort} desc={f.desc} onSort={onSort} />
                  <SortHead id="normalizedType" label="Type" sort={f.sort} desc={f.desc} onSort={onSort} />
                  <SortHead id="lengthMax" label="Length" sort={f.sort} desc={f.desc} onSort={onSort} align="right" />
                  <TableCell>Required</TableCell>
                  <TableCell>Object</TableCell>
                  <TableCell>Repository</TableCell>
                </TableRow>
              </TableHead>
              <TableBody>
                {fields.data.items.map((x) => (
                  <TableRow key={x.id} hover onClick={() => navigate(`/intel/fields/${x.id}`)} sx={{ cursor: 'pointer', opacity: x.removed ? 0.55 : 1 }}>
                    <TableCell>
                      <Typography variant="body2" sx={{ ...mono, fontWeight: 600 }}>{x.name}</Typography>
                      {x.description && <Typography variant="caption" color="text.secondary">{x.description}</Typography>}
                    </TableCell>
                    <TableCell>
                      <Chip size="small" label={x.normalizedType.toLowerCase() + (x.itemType ? ` of ${x.itemType.toLowerCase()}` : '')} />
                      <Typography variant="caption" component="div" color="text.secondary" sx={mono}>{x.dataType}</Typography>
                    </TableCell>
                    <TableCell align="right">{x.lengthMax ?? (x.precision != null ? `${x.precision},${x.scale ?? 0}` : '')}</TableCell>
                    <TableCell>{x.required ? 'required' : 'optional'}</TableCell>
                    <TableCell>{x.objectName}</TableCell>
                    <TableCell>
                      <Typography variant="body2">{x.repositoryName}</Typography>
                      <Typography variant="caption" color="text.secondary" sx={mono}>{x.path}</Typography>
                    </TableCell>
                  </TableRow>
                ))}
              </TableBody>
            </Table>
            <TablePagination component="div" count={fields.data.total} page={f.page} rowsPerPage={f.size}
              onPageChange={(_, page) => set({ page })} onRowsPerPageChange={(e) => set({ size: Number(e.target.value), page: 0 })}
              rowsPerPageOptions={[25, 50, 100, 200]} />
          </Paper>
        )}
      </Box>
    </>
  )
}

export function DiscoveredFieldPage() {
  const { fieldId } = useParams()
  const detail = useQuery({ queryKey: intelKeys.field(fieldId!), queryFn: () => intel.field(fieldId!) })
  const d = detail.data
  const f = d?.field
  const rows: [string, React.ReactNode][] = f ? [
    ['Name in the source', <span style={mono}>{f.name}</span>],
    ['Name when serialized', f.serializedName ? <span style={mono}>{f.serializedName}</span> : 'not serialized'],
    ['Type as written', <span style={mono}>{f.dataType}</span>],
    ['Normalized type', f.normalizedType.toLowerCase() + (f.itemType ? ` of ${f.itemType.toLowerCase()}` : '') + (f.refTypeName ? ` (${f.refTypeName})` : '')],
    ['Length', f.lengthMin != null || f.lengthMax != null ? `${f.lengthMin ?? 0} to ${f.lengthMax ?? 'no limit'}` : '—'],
    ['Precision and scale', f.precision != null ? `${f.precision}${f.scale != null ? `, ${f.scale}` : ''}` : '—'],
    ['Required', f.required ? 'yes' : 'no'],
    ['Nullable', f.nullable == null ? 'not stated' : f.nullable ? 'yes' : 'no'],
    ['Default', f.defaultValue ?? '—'],
    ['Validation constraints', Object.keys(f.constraints).length ? <span style={mono}>{JSON.stringify(f.constraints)}</span> : '—'],
    ['Allowed values', f.enumValues.length ? f.enumValues.join(', ') : '—'],
    ['Description', f.description ?? '—'],
    ['Annotations', f.annotations.length ? <span style={mono}>{f.annotations.join(' ')}</span> : '—'],
    ['Line', f.line ?? '—'],
  ] : []
  return (
    <>
      <IntelHeader title={f ? `${d!.object.name}.${f.name}` : 'Field'} subtitle={d ? `${d.object.repositoryName} · ${d.object.path}` : undefined}
        actions={<Stack direction="row" spacing={2} sx={{ alignItems: 'center' }}>{f && !f.removed && <DraftFieldButton fieldIds={[f.id]} label="Draft canonical field" variant="outlined" />}{f && <Link component={RouterLink} to={lineageLink('DISCOVERED_FIELD', f.id)}>Lineage</Link>}<Link component={RouterLink} to="/intel/fields">All fields</Link></Stack>} />
      <Box sx={{ p: 3 }}>
        <ErrorSummary error={detail.error} />
        {d && f && (
          <Stack spacing={2}>
            <LineageTrail lineage={d.lineage} />
            {f.removed && <Alert severity="warning">The last scan no longer found this field.</Alert>}
            <Paper variant="outlined">
              <Table size="small" aria-label="Field metadata">
                <TableBody>
                  {rows.map(([k, v]) => (
                    <TableRow key={k}><TableCell sx={{ width: 220, color: 'text.secondary' }}>{k}</TableCell><TableCell>{v}</TableCell></TableRow>
                  ))}
                </TableBody>
              </Table>
            </Paper>
            <Changes changes={d.history} title="Changes found by scans" />
          </Stack>
        )}
      </Box>
    </>
  )
}
