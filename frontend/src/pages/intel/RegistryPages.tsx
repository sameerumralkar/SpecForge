import { Fragment, useState } from 'react'
import { Link as RouterLink, useLocation, useNavigate, useParams } from 'react-router'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import {
  Alert, Autocomplete, Box, Button, Checkbox, Chip, Dialog, DialogActions, DialogContent, DialogTitle, FormControlLabel, IconButton, Link,
  MenuItem, Paper, Stack, Tab, Table, TableBody, TableCell, TableHead, TableRow, Tabs, TextField, Tooltip, Typography,
} from '@mui/material'
import AddIcon from '@mui/icons-material/Add'
import DeleteOutlinedIcon from '@mui/icons-material/DeleteOutlined'
import EditOutlinedIcon from '@mui/icons-material/EditOutlined'
import {
  registry, registryKeys, VERSION_STATUS_LABEL, type Cardinality, type Detail, type Domain, type DomainRequest, type FieldDef, type Kind,
  type MappingView, type MemberRequest, type ObjectDef, type RelationshipRequest, type RelationshipType, type Summary, type VersionStatus,
  type VersionSummary, type VersionView,
} from '../../api/registry'
import { useProjects } from '../../api/hooks'
import type { FieldType, Project } from '../../api/types'
import { useAccess } from '../../lib/access'
import { ErrorSummary } from '../../components/ErrorSummary'
import { ConfirmDialog } from '../../components/ConfirmDialog'
import { IntelHeader } from './IntelLayout'
import { useFilters } from './InventoryPages'
import { mono, when } from './parts'
import { lineageLink } from '../../api/lineage'

const FIELD_TYPES: FieldType[] = ['STRING', 'INTEGER', 'LONG', 'NUMBER', 'DECIMAL', 'BOOLEAN', 'DATE', 'DATE_TIME', 'UUID', 'ARRAY']
const SCALARS: FieldType[] = FIELD_TYPES.filter((t) => t !== 'ARRAY')
const CARDINALITIES: Cardinality[] = ['1', '0..1', '0..*', '1..*']
const STATUS_COLOR: Record<VersionStatus, 'default' | 'info' | 'error' | 'success'> = {
  DRAFT: 'default', SUBMITTED: 'info', REJECTED: 'error', APPROVED: 'success', SUPERSEDED: 'default',
}
const kindPath = (k: Kind) => (k === 'FIELD' ? 'fields' : 'objects')
const blank = (s: string) => (s.trim() === '' ? null : s.trim())
const num = (s: string) => (s.trim() === '' ? null : Number(s))

export function VersionChip({ status, version }: { status: VersionStatus; version?: number }) {
  return (
    <Chip size="small" color={STATUS_COLOR[status]} variant={status === 'SUPERSEDED' || status === 'DRAFT' ? 'outlined' : 'filled'}
      label={`${version ? `v${version} · ` : ''}${VERSION_STATUS_LABEL[status]}`} />
  )
}

function useDomains() {
  return useQuery({ queryKey: registryKeys.domains, queryFn: registry.domains })
}

function DomainSelect({ value, onChange }: { value: string; onChange: (v: string) => void }) {
  const domains = useDomains().data ?? []
  return (
    <TextField select size="small" label="Business domain" value={value} onChange={(e) => onChange(e.target.value)} sx={{ minWidth: 200 }}
      slotProps={{ select: { displayEmpty: true }, inputLabel: { shrink: true } }}>
      <MenuItem value="">None</MenuItem>
      {domains.map((d) => <MenuItem key={d.id} value={d.id}>{d.name}</MenuItem>)}
    </TextField>
  )
}

function useInvalidate() {
  const client = useQueryClient()
  return () => client.invalidateQueries({ queryKey: registryKeys.all })
}

// ================================================================== domains

export function DomainsPage() {
  const can = useAccess().can('CANONICAL_EDIT')
  const domains = useDomains()
  const invalidate = useInvalidate()
  const [editing, setEditing] = useState<Domain | 'new' | null>(null)
  const [removing, setRemoving] = useState<Domain | null>(null)
  const remove = useMutation({ mutationFn: (d: Domain) => registry.deleteDomain(d.id), onSuccess: () => { setRemoving(null); invalidate() } })
  return (
    <>
      <IntelHeader title="Business domains" subtitle="The areas canonical fields and objects belong to. A name is unique within its domain."
        actions={can && <Button variant="contained" startIcon={<AddIcon />} onClick={() => setEditing('new')}>Add domain</Button>} />
      <Box sx={{ p: 3 }}>
        <ErrorSummary error={domains.error ?? remove.error} />
        <Paper variant="outlined">
          <Table size="small" aria-label="Business domains">
            <TableHead><TableRow><TableCell>Domain</TableCell><TableCell>Owner</TableCell><TableCell>Description</TableCell>
              <TableCell align="right">Fields</TableCell><TableCell align="right">Objects</TableCell><TableCell /></TableRow></TableHead>
            <TableBody>
              {domains.data?.map((d) => (
                <TableRow key={d.id}>
                  <TableCell sx={{ fontWeight: 600 }}>{d.name}</TableCell>
                  <TableCell>{d.owner ?? '—'}</TableCell>
                  <TableCell>{d.description ?? '—'}</TableCell>
                  <TableCell align="right"><Link component={RouterLink} to={`/intel/registry/fields?domainId=${d.id}`}>{d.fields}</Link></TableCell>
                  <TableCell align="right"><Link component={RouterLink} to={`/intel/registry/objects?domainId=${d.id}`}>{d.objects}</Link></TableCell>
                  <TableCell align="right">
                    {can && (
                      <>
                        <IconButton size="small" aria-label={`Edit ${d.name}`} onClick={() => setEditing(d)}><EditOutlinedIcon fontSize="small" /></IconButton>
                        <IconButton size="small" aria-label={`Remove ${d.name}`} onClick={() => setRemoving(d)}><DeleteOutlinedIcon fontSize="small" /></IconButton>
                      </>
                    )}
                  </TableCell>
                </TableRow>
              ))}
              {domains.data && !domains.data.length && (
                <TableRow><TableCell colSpan={6}><Typography variant="body2" color="text.secondary" sx={{ py: 2 }}>No business domains yet.</Typography></TableCell></TableRow>
              )}
            </TableBody>
          </Table>
        </Paper>
      </Box>
      {editing && <DomainDialog domain={editing === 'new' ? null : editing} onClose={() => setEditing(null)} onSaved={invalidate} />}
      {removing && (
        <ConfirmDialog open title={`Remove ${removing.name}?`} confirmLabel="Remove" onClose={() => setRemoving(null)}
          onConfirm={() => remove.mutate(removing)}>
          Only a domain nothing belongs to can be removed.
        </ConfirmDialog>
      )}
    </>
  )
}

function DomainDialog({ domain, onClose, onSaved }: { domain: Domain | null; onClose: () => void; onSaved: () => void }) {
  const [form, setForm] = useState<DomainRequest>({ name: domain?.name ?? '', description: domain?.description ?? '', owner: domain?.owner ?? '' })
  const save = useMutation({
    mutationFn: () => (domain ? registry.updateDomain(domain.id, form) : registry.createDomain(form)),
    onSuccess: () => { onSaved(); onClose() },
  })
  return (
    <Dialog open onClose={onClose} maxWidth="sm" fullWidth>
      <DialogTitle>{domain ? `Edit ${domain.name}` : 'Add a business domain'}</DialogTitle>
      <DialogContent>
        <Stack spacing={2} sx={{ pt: 1 }}>
          <TextField label="Name" value={form.name} onChange={(e) => setForm({ ...form, name: e.target.value })} placeholder="customer" />
          <TextField label="Owner (optional)" value={form.owner ?? ''} onChange={(e) => setForm({ ...form, owner: e.target.value })} placeholder="CRM team" />
          <TextField label="Description (optional)" value={form.description ?? ''} multiline minRows={2}
            onChange={(e) => setForm({ ...form, description: e.target.value })} />
          <ErrorSummary error={save.error} />
        </Stack>
      </DialogContent>
      <DialogActions>
        <Button onClick={onClose}>Cancel</Button>
        <Button variant="contained" disabled={save.isPending} onClick={() => save.mutate()}>{domain ? 'Save' : 'Add'}</Button>
      </DialogActions>
    </Dialog>
  )
}

// ================================================================== lists

export function RegistryListPage({ kind }: { kind: Kind }) {
  const navigate = useNavigate()
  const can = useAccess().can('CANONICAL_EDIT')
  const [f, set] = useFilters({ q: '', domainId: '', status: '' })
  const filter = { q: f.q || undefined, domainId: f.domainId || undefined, status: f.status || undefined }
  const list = useQuery({ queryKey: registryKeys.list(kind, filter), queryFn: () => registry.list(kind, filter), placeholderData: (p) => p })
  const [creating, setCreating] = useState(false)
  const field = kind === 'FIELD'
  return (
    <>
      <IntelHeader title={field ? 'Canonical fields' : 'Canonical objects'}
        subtitle={field ? 'Standard fields, defined once. Canonical objects hold them; discovered fields map to them.'
          : 'Standard objects, made of canonical fields and related to other canonical objects. Projects use their approved versions.'}
        actions={can && <Button variant="contained" startIcon={<AddIcon />} onClick={() => setCreating(true)}>New canonical {field ? 'field' : 'object'}</Button>} />
      <Box sx={{ p: 3 }}>
        <Stack direction="row" spacing={1.5} sx={{ mb: 2, flexWrap: 'wrap', rowGap: 1.5 }}>
          <TextField size="small" label="Search" value={f.q} onChange={(e) => set({ q: e.target.value })} sx={{ width: 240 }} />
          <DomainSelect value={f.domainId} onChange={(v) => set({ domainId: v })} />
          <TextField select size="small" label="Status" value={f.status} onChange={(e) => set({ status: e.target.value })} sx={{ width: 220 }}
            slotProps={{ select: { displayEmpty: true }, inputLabel: { shrink: true } }}>
            <MenuItem value="">Any</MenuItem>
            <MenuItem value="APPROVED">Has an approved version</MenuItem>
            <MenuItem value="DRAFT">Never approved</MenuItem>
            <MenuItem value="PENDING">With an open version</MenuItem>
          </TextField>
        </Stack>
        <ErrorSummary error={list.error} />
        <Paper variant="outlined">
          <Table size="small" aria-label={field ? 'Canonical fields' : 'Canonical objects'}>
            <TableHead>
              <TableRow>
                <TableCell>Name</TableCell><TableCell>Domain</TableCell><TableCell>{field ? 'Type' : 'Fields'}</TableCell><TableCell>Approved</TableCell>
                <TableCell>Open version</TableCell><TableCell align="right">Mappings</TableCell><TableCell align="right">{field ? 'In objects' : 'In projects'}</TableCell>
              </TableRow>
            </TableHead>
            <TableBody>
              {list.data?.map((s) => (
                <TableRow key={s.id} hover sx={{ cursor: 'pointer' }} onClick={() => navigate(`/intel/registry/${kindPath(kind)}/${s.id}`)}>
                  <TableCell>
                    <Typography sx={{ ...mono, fontWeight: 600 }}>{s.name}</Typography>
                    {s.description && <Typography variant="caption" color="text.secondary">{s.description}</Typography>}
                  </TableCell>
                  <TableCell>{s.domainName ?? '—'}</TableCell>
                  <TableCell sx={field ? mono : undefined}>{field ? s.type : s.fields}</TableCell>
                  <TableCell>{s.currentVersion ? <VersionChip status="APPROVED" version={s.currentVersion} /> : '—'}</TableCell>
                  <TableCell>{s.openVersion && s.openStatus ? <VersionChip status={s.openStatus} version={s.openVersion} /> : '—'}</TableCell>
                  <TableCell align="right">{s.mappings}</TableCell>
                  <TableCell align="right">{s.uses}</TableCell>
                </TableRow>
              ))}
              {list.data && !list.data.length && (
                <TableRow><TableCell colSpan={7}><Typography variant="body2" color="text.secondary" sx={{ py: 2 }}>
                  Nothing here yet. Create one, or draft one from the review workbench or the duplicate candidates.
                </Typography></TableCell></TableRow>
              )}
            </TableBody>
          </Table>
        </Paper>
      </Box>
      {creating && (field
        ? <FieldDialog onClose={() => setCreating(false)} onSaved={(d) => navigate(`/intel/registry/fields/${d.summary.id}`)} />
        : <ObjectDialog onClose={() => setCreating(false)} onSaved={(d) => navigate(`/intel/registry/objects/${d.summary.id}`)} />)}
    </>
  )
}

// ================================================================== editing drafts

function FieldDialog({ detail, onClose, onSaved }: { detail?: Detail; onClose: () => void; onSaved: (d: Detail) => void }) {
  const d = (detail?.open?.definition ?? {}) as FieldDef
  const [name, setName] = useState(detail?.summary.name ?? '')
  const [domainId, setDomainId] = useState(detail?.summary.domainId ?? '')
  const [type, setType] = useState<FieldType>(d.type ?? 'STRING')
  const [itemType, setItemType] = useState<FieldType>(d.itemType ?? 'STRING')
  const [s, setS] = useState({
    format: d.format ?? '', description: d.description ?? '', example: d.example ?? '', minLength: d.minLength?.toString() ?? '',
    maxLength: d.maxLength?.toString() ?? '', minimum: d.minimum?.toString() ?? '', maximum: d.maximum?.toString() ?? '', pattern: d.pattern ?? '',
    enumValues: (d.enumValues ?? []).join(', '), aliases: (d.aliases ?? []).join(', '), changeNote: detail?.open?.changeNote ?? '',
  })
  const approvedBefore = !!detail?.summary.currentVersion
  const save = useMutation({
    mutationFn: () => {
      const definition: FieldDef = {
        type, itemType: type === 'ARRAY' ? itemType : null, format: blank(s.format), description: blank(s.description), example: blank(s.example),
        minLength: num(s.minLength), maxLength: num(s.maxLength), minimum: num(s.minimum), maximum: num(s.maximum), pattern: blank(s.pattern),
        enumValues: s.enumValues.split(',').map((x) => x.trim()).filter(Boolean), aliases: s.aliases.split(',').map((x) => x.trim()).filter(Boolean),
      }
      const body = { name: name.trim(), domainId: domainId || null, definition, changeNote: blank(s.changeNote) }
      return detail ? registry.updateField(detail.summary.id, body) : registry.createField(body)
    },
    onSuccess: (res) => { onSaved(res); onClose() },
  })
  const text = (key: keyof typeof s, label: string, props: object = {}) => (
    <TextField size="small" label={label} value={s[key]} onChange={(e) => setS({ ...s, [key]: e.target.value })} {...props} />
  )
  return (
    <Dialog open onClose={onClose} maxWidth="md" fullWidth>
      <DialogTitle>{detail ? `Edit ${detail.summary.name} v${detail.open?.version}` : 'New canonical field'}</DialogTitle>
      <DialogContent>
        <Stack spacing={2} sx={{ pt: 1 }}>
          <Stack direction="row" spacing={2}>
            <TextField size="small" label="Name" value={name} onChange={(e) => setName(e.target.value)} disabled={approvedBefore} sx={{ flex: 1 }}
              helperText={approvedBefore ? 'Fixed once a version is approved' : 'camelCase, e.g. customerId'} />
            {approvedBefore ? <TextField size="small" label="Business domain" value={detail?.summary.domainName ?? 'None'} disabled />
              : <DomainSelect value={domainId} onChange={setDomainId} />}
          </Stack>
          <Stack direction="row" spacing={2}>
            <TextField select size="small" label="Type" value={type} onChange={(e) => setType(e.target.value as FieldType)} sx={{ width: 180 }}>
              {FIELD_TYPES.map((t) => <MenuItem key={t} value={t}>{t === 'ARRAY' ? 'List' : t.toLowerCase().replace('_', ' ')}</MenuItem>)}
            </TextField>
            {type === 'ARRAY' && (
              <TextField select size="small" label="Of" value={itemType} onChange={(e) => setItemType(e.target.value as FieldType)} sx={{ width: 160 }}>
                {SCALARS.map((t) => <MenuItem key={t} value={t}>{t.toLowerCase().replace('_', ' ')}</MenuItem>)}
              </TextField>
            )}
            {text('format', 'Format (optional)', { sx: { width: 160 }, placeholder: 'email' })}
          </Stack>
          {text('description', 'Description', { multiline: true, minRows: 2 })}
          <Stack direction="row" spacing={2}>
            {text('minLength', 'Min length', { type: 'number', sx: { width: 130 } })}
            {text('maxLength', 'Max length', { type: 'number', sx: { width: 130 } })}
            {text('minimum', 'Minimum', { type: 'number', sx: { width: 130 } })}
            {text('maximum', 'Maximum', { type: 'number', sx: { width: 130 } })}
          </Stack>
          {text('pattern', 'Pattern (optional)', { slotProps: { htmlInput: { style: mono } } })}
          <Stack direction="row" spacing={2}>
            {text('enumValues', 'Allowed values (optional)', { sx: { flex: 1 }, helperText: 'Separated by commas' })}
            {text('example', 'Example (optional)', { sx: { flex: 1 } })}
          </Stack>
          {text('aliases', 'Also known as (optional)', { helperText: 'Names it goes by in the repositories, separated by commas' })}
          {text('changeNote', 'What changed (optional)', { helperText: 'Shown to the approver and in the history' })}
          <ErrorSummary error={save.error} />
        </Stack>
      </DialogContent>
      <DialogActions>
        <Button onClick={onClose}>Cancel</Button>
        <Button variant="contained" disabled={save.isPending} onClick={() => save.mutate()}>{detail ? 'Save draft' : 'Create draft'}</Button>
      </DialogActions>
    </Dialog>
  )
}

function ObjectDialog({ detail, onClose, onSaved }: { detail?: Detail; onClose: () => void; onSaved: (d: Detail) => void }) {
  const open = detail?.open
  const def = (open?.definition ?? {}) as ObjectDef
  const [name, setName] = useState(detail?.summary.name ?? '')
  const [domainId, setDomainId] = useState(detail?.summary.domainId ?? '')
  const [description, setDescription] = useState(def.description ?? '')
  const [changeNote, setChangeNote] = useState(open?.changeNote ?? '')
  const [members, setMembers] = useState<(MemberRequest & { fieldName: string })[]>(open?.members.map((m) => ({
    canonicalFieldId: m.canonicalFieldId, fieldName: m.fieldName, propertyName: m.propertyName, required: m.required, description: m.description,
  })) ?? [])
  const [rels, setRels] = useState<(RelationshipRequest & { targetName: string })[]>(open?.relationships.map((r) => ({
    targetObjectId: r.targetObjectId, targetName: r.targetName, type: r.type, propertyName: r.propertyName, cardinality: r.cardinality,
    required: r.required, description: r.description,
  })) ?? [])
  const fields = useQuery({ queryKey: registryKeys.list('FIELD', {}), queryFn: () => registry.list('FIELD', {}) }).data ?? []
  const objects = useQuery({ queryKey: registryKeys.list('OBJECT', {}), queryFn: () => registry.list('OBJECT', {}) }).data ?? []
  const approvedBefore = !!detail?.summary.currentVersion
  const save = useMutation({
    mutationFn: () => {
      const body = {
        name: name.trim(), domainId: domainId || null, description: blank(description), changeNote: blank(changeNote),
        members: members.map(({ fieldName: _f, ...m }) => ({ ...m, propertyName: blank(m.propertyName ?? '') })),
        relationships: rels.map(({ targetName: _t, ...r }) => r),
      }
      return detail ? registry.updateObject(detail.summary.id, body) : registry.createObject(body)
    },
    onSuccess: (res) => { onSaved(res); onClose() },
  })
  const setMember = (i: number, patch: Partial<MemberRequest>) => setMembers(members.map((m, j) => (j === i ? { ...m, ...patch } : m)))
  const setRel = (i: number, patch: Partial<RelationshipRequest>) => setRels(rels.map((r, j) => (j === i ? { ...r, ...patch } : r)))
  return (
    <Dialog open onClose={onClose} maxWidth="md" fullWidth>
      <DialogTitle>{detail ? `Edit ${detail.summary.name} v${open?.version}` : 'New canonical object'}</DialogTitle>
      <DialogContent>
        <Stack spacing={2} sx={{ pt: 1 }}>
          <Stack direction="row" spacing={2}>
            <TextField size="small" label="Name" value={name} onChange={(e) => setName(e.target.value)} disabled={approvedBefore} sx={{ flex: 1 }}
              helperText={approvedBefore ? 'Fixed once a version is approved' : 'PascalCase, e.g. Customer'} />
            {approvedBefore ? <TextField size="small" label="Business domain" value={detail?.summary.domainName ?? 'None'} disabled />
              : <DomainSelect value={domainId} onChange={setDomainId} />}
          </Stack>
          <TextField size="small" label="Description" value={description} onChange={(e) => setDescription(e.target.value)} multiline minRows={2} />
          <Typography variant="subtitle2">Fields</Typography>
          {members.map((m, i) => (
            <Stack key={`${m.canonicalFieldId}-${i}`} direction="row" spacing={1} sx={{ alignItems: 'center' }}>
              <Typography sx={{ ...mono, width: 180 }}>{m.fieldName}</Typography>
              <TextField size="small" label="Property name" value={m.propertyName ?? ''} placeholder={m.fieldName}
                onChange={(e) => setMember(i, { propertyName: e.target.value })} sx={{ width: 200 }} />
              <FormControlLabel control={<Checkbox size="small" checked={m.required} onChange={(e) => setMember(i, { required: e.target.checked })} />}
                label="Required" />
              <IconButton size="small" aria-label={`Remove ${m.fieldName}`} onClick={() => setMembers(members.filter((_, j) => j !== i))}>
                <DeleteOutlinedIcon fontSize="small" />
              </IconButton>
            </Stack>
          ))}
          <Autocomplete size="small" options={fields} getOptionLabel={(o: Summary) => `${o.name}${o.domainName ? ` (${o.domainName})` : ''}`}
            value={null} blurOnSelect clearOnBlur
            onChange={(_, o) => o && setMembers([...members, { canonicalFieldId: o.id, fieldName: o.name, propertyName: null, required: false }])}
            renderInput={(p) => <TextField {...p} label="Add a canonical field" />} />
          <Typography variant="subtitle2">Relationships</Typography>
          {rels.map((r, i) => (
            <Stack key={`${r.targetObjectId}-${i}`} direction="row" spacing={1} sx={{ alignItems: 'center', flexWrap: 'wrap', rowGap: 1 }}>
              <TextField select size="small" label="Kind" value={r.type} onChange={(e) => setRel(i, { type: e.target.value as RelationshipType })} sx={{ width: 140 }}>
                <MenuItem value="COMPOSES">Holds</MenuItem><MenuItem value="REFERENCES">Refers to</MenuItem><MenuItem value="INHERITS">Extends</MenuItem>
              </TextField>
              <Typography sx={{ ...mono, width: 150 }}>{r.targetName}</Typography>
              {r.type !== 'INHERITS' && (
                <>
                  <TextField size="small" label="Property name" value={r.propertyName ?? ''} onChange={(e) => setRel(i, { propertyName: e.target.value })}
                    sx={{ width: 170 }} />
                  <TextField select size="small" label="How many" value={r.cardinality} sx={{ width: 110 }}
                    onChange={(e) => setRel(i, { cardinality: e.target.value as Cardinality })}>
                    {CARDINALITIES.map((c) => <MenuItem key={c} value={c}>{c}</MenuItem>)}
                  </TextField>
                  <FormControlLabel control={<Checkbox size="small" checked={r.required} onChange={(e) => setRel(i, { required: e.target.checked })} />}
                    label="Required" />
                </>
              )}
              <IconButton size="small" aria-label={`Remove ${r.targetName}`} onClick={() => setRels(rels.filter((_, j) => j !== i))}>
                <DeleteOutlinedIcon fontSize="small" />
              </IconButton>
            </Stack>
          ))}
          <Autocomplete size="small" options={objects.filter((o) => o.id !== detail?.summary.id)} getOptionLabel={(o: Summary) => o.name}
            value={null} blurOnSelect clearOnBlur
            onChange={(_, o) => o && setRels([...rels, { targetObjectId: o.id, targetName: o.name, type: 'COMPOSES',
              propertyName: o.name.charAt(0).toLowerCase() + o.name.slice(1), cardinality: '0..1', required: false }])}
            renderInput={(p) => <TextField {...p} label="Add a relationship to a canonical object" />} />
          <TextField size="small" label="What changed (optional)" value={changeNote} onChange={(e) => setChangeNote(e.target.value)}
            helperText="Shown to the approver and in the history" />
          <ErrorSummary error={save.error} />
        </Stack>
      </DialogContent>
      <DialogActions>
        <Button onClick={onClose}>Cancel</Button>
        <Button variant="contained" disabled={save.isPending} onClick={() => save.mutate()}>{detail ? 'Save draft' : 'Create draft'}</Button>
      </DialogActions>
    </Dialog>
  )
}

// ================================================================== the version lifecycle

/** What can be done with a version now: submit, withdraw, approve or reject (with a reason), discard, or start the next. */
function Lifecycle({ detail, onEdit }: { detail: Detail; onEdit: () => void }) {
  const access = useAccess()
  const invalidate = useInvalidate()
  const [comment, setComment] = useState('')
  const [confirmDiscard, setConfirmDiscard] = useState(false)
  const kind = detail.summary.kind
  const v = detail.open
  const act = useMutation({
    mutationFn: async (what: string) => {
      if (what === 'new') return registry.newVersion(kind, detail.summary.id)
      if (!v) return
      if (what === 'submit') return registry.submit(v.id, comment)
      if (what === 'withdraw') return registry.withdraw(v.id)
      if (what === 'approve') return registry.approve(v.id, comment)
      if (what === 'reject') return registry.reject(v.id, comment)
      if (what === 'discard') return registry.discard(kind, detail.summary.id)
    },
    onSuccess: () => { setComment(''); invalidate() },
  })
  const editor = access.can('CANONICAL_EDIT')
  return (
    <Paper variant="outlined" sx={{ p: 2 }}>
      <Stack spacing={1.5}>
        {!v && (
          <Stack direction="row" spacing={1.5} sx={{ alignItems: 'center' }}>
            <Typography variant="body2">Version {detail.summary.currentVersion} is approved and won't change.</Typography>
            {editor && <Button variant="outlined" disabled={act.isPending} onClick={() => act.mutate('new')}>Start version {(detail.summary.currentVersion ?? 0) + 1}</Button>}
          </Stack>
        )}
        {v && (
          <>
            <Stack direction="row" spacing={1} sx={{ alignItems: 'center', flexWrap: 'wrap' }}>
              <VersionChip status={v.status} version={v.version} />
              {v.submittedBy && v.status === 'SUBMITTED' && <Typography variant="body2" color="text.secondary">submitted by {v.submittedBy}, {when(v.submittedAt)}</Typography>}
            </Stack>
            {v.status === 'REJECTED' && v.decisionComment && <Alert severity="error">Rejected by {v.decidedBy}: {v.decisionComment}</Alert>}
            {v.status === 'SUBMITTED' && v.approveBlockedBy && <Alert severity="info">Can't be approved yet: {v.approveBlockedBy}.</Alert>}
            {(v.canEdit || v.canApprove || (v.status === 'SUBMITTED' && editor)) && (
              <TextField size="small" label="Comment (optional)" value={comment} onChange={(e) => setComment(e.target.value)}
                helperText={v.canApprove ? 'Required to reject: tell the maker what to change' : 'Kept with the version'} />
            )}
            <Stack direction="row" spacing={1} sx={{ flexWrap: 'wrap', rowGap: 1 }}>
              {v.canEdit && <Button startIcon={<EditOutlinedIcon />} onClick={onEdit}>Edit draft</Button>}
              {v.canEdit && <Button variant="contained" disabled={act.isPending} onClick={() => act.mutate('submit')}>Submit for approval</Button>}
              {v.status === 'SUBMITTED' && editor && <Button disabled={act.isPending} onClick={() => act.mutate('withdraw')}>Withdraw</Button>}
              {v.canApprove && (
                <Button variant="contained" color="success" disabled={act.isPending || !!v.approveBlockedBy} onClick={() => act.mutate('approve')}>Approve</Button>
              )}
              {v.canApprove && <Button variant="outlined" color="error" disabled={act.isPending} onClick={() => act.mutate('reject')}>Reject</Button>}
              {v.canEdit && <Button color="error" disabled={act.isPending} onClick={() => setConfirmDiscard(true)}>Discard draft</Button>}
            </Stack>
          </>
        )}
        <ErrorSummary error={act.error} />
      </Stack>
      {confirmDiscard && (
        <ConfirmDialog open title={`Discard version ${v?.version}?`} confirmLabel="Discard" onClose={() => setConfirmDiscard(false)}
          onConfirm={() => { setConfirmDiscard(false); act.mutate('discard') }}>
          {detail.summary.currentVersion ? 'The approved version stays as it is.' : `${detail.summary.name} has never been approved: it goes with its draft.`}
        </ConfirmDialog>
      )}
    </Paper>
  )
}

function FieldDefTable({ d }: { d: FieldDef }) {
  const rows: [string, string | null | undefined][] = [
    ['Type', `${d.type?.toLowerCase()}${d.itemType ? ` of ${d.itemType.toLowerCase()}` : ''}${d.format ? ` (${d.format})` : ''}`],
    ['Description', d.description],
    ['Length', d.minLength != null || d.maxLength != null ? `${d.minLength ?? 0}–${d.maxLength ?? '∞'}` : null],
    ['Range', d.minimum != null || d.maximum != null ? `${d.minimum ?? '−∞'} – ${d.maximum ?? '∞'}` : null],
    ['Pattern', d.pattern], ['Allowed values', d.enumValues?.join(', ')], ['Example', d.example], ['Also known as', d.aliases?.join(', ')],
  ]
  return (
    <Table size="small">
      <TableBody>
        {rows.filter(([, v]) => v).map(([k, v]) => (
          <TableRow key={k}><TableCell sx={{ width: 140, color: 'text.secondary' }}>{k}</TableCell><TableCell sx={k === 'Pattern' ? mono : undefined}>{v}</TableCell></TableRow>
        ))}
      </TableBody>
    </Table>
  )
}

function ObjectVersionTable({ v }: { v: VersionView }) {
  const def = v.definition as ObjectDef
  return (
    <Stack spacing={1}>
      {def.description && <Typography variant="body2">{def.description}</Typography>}
      <Table size="small" aria-label={`${v.name} v${v.version} fields`}>
        <TableHead><TableRow><TableCell>Property</TableCell><TableCell>Is</TableCell><TableCell>Type</TableCell><TableCell>Required</TableCell></TableRow></TableHead>
        <TableBody>
          {v.members.map((m) => (
            <TableRow key={m.propertyName}>
              <TableCell sx={mono}>{m.propertyName}</TableCell>
              <TableCell>
                <Link component={RouterLink} to={`/intel/registry/fields/${m.canonicalFieldId}`} sx={mono}>{m.fieldName}</Link>
                {m.fieldVersion ? <Typography component="span" variant="caption" color="text.secondary"> v{m.fieldVersion}</Typography> : null}
                {m.newerAvailable && <Tooltip title={`v${m.fieldCurrentVersion} is approved since: a new version of this object can take it`}>
                  <Chip size="small" variant="outlined" color="info" label="newer" sx={{ ml: 0.5 }} /></Tooltip>}
              </TableCell>
              <TableCell sx={{ ...mono, color: 'text.secondary' }}>{m.definition ? `${m.definition.type?.toLowerCase()}${m.definition.maxLength ? `(${m.definition.maxLength})` : ''}` : '—'}</TableCell>
              <TableCell>{m.required ? 'yes' : 'no'}</TableCell>
            </TableRow>
          ))}
          {v.relationships.map((r) => (
            <TableRow key={`${r.type}-${r.propertyName ?? r.targetName}`}>
              <TableCell sx={mono}>{r.propertyName ?? '—'}</TableCell>
              <TableCell>
                {r.type === 'INHERITS' ? 'extends ' : r.type === 'REFERENCES' ? 'refers to ' : 'holds '}
                <Link component={RouterLink} to={`/intel/registry/objects/${r.targetObjectId}`} sx={mono}>{r.targetName}</Link>
                {r.targetVersion ? <Typography component="span" variant="caption" color="text.secondary"> v{r.targetVersion}</Typography> : null}
              </TableCell>
              <TableCell sx={{ ...mono, color: 'text.secondary' }}>{r.type === 'INHERITS' ? '' : r.cardinality}</TableCell>
              <TableCell>{r.required ? 'yes' : 'no'}</TableCell>
            </TableRow>
          ))}
        </TableBody>
      </Table>
    </Stack>
  )
}

function VersionPanel({ title, v }: { title: string; v: VersionView }) {
  return (
    <Paper variant="outlined" sx={{ p: 2, flex: 1, minWidth: 320 }}>
      <Stack direction="row" spacing={1} sx={{ alignItems: 'center', mb: 1 }}>
        <Typography variant="subtitle2">{title}</Typography>
        <VersionChip status={v.status} version={v.version} />
      </Stack>
      {v.kind === 'FIELD' ? <FieldDefTable d={v.definition as FieldDef} /> : <ObjectVersionTable v={v} />}
      {v.changeNote && <Typography variant="body2" color="text.secondary" sx={{ mt: 1 }}>Change: {v.changeNote}</Typography>}
    </Paper>
  )
}

function DiffLines({ id }: { id: string }) {
  const diff = useQuery({ queryKey: registryKeys.diff(id), queryFn: () => registry.diff(id) })
  if (!diff.data) return null
  return (
    <Box component="ul" sx={{ m: 0, pl: 2.5 }} aria-label="Changes">
      {diff.data.changes.map((c) => <Typography component="li" variant="body2" key={c} sx={mono}>{c}</Typography>)}
    </Box>
  )
}

function History({ versions }: { versions: VersionSummary[] }) {
  const [shown, setShown] = useState<string | null>(null)
  return (
    <Table size="small" aria-label="Versions">
      <TableHead><TableRow><TableCell>Version</TableCell><TableCell>Change</TableCell><TableCell>Made</TableCell><TableCell>Decided</TableCell><TableCell /></TableRow></TableHead>
      <TableBody>
        {versions.map((v) => (
          <Fragment key={v.id}>
            <TableRow>
              <TableCell><VersionChip status={v.status} version={v.version} /></TableCell>
              <TableCell>{v.changeNote ?? '—'}</TableCell>
              <TableCell>{v.createdBy}, {when(v.createdAt)}</TableCell>
              <TableCell>{v.decidedBy ? `${v.decidedBy}, ${when(v.decidedAt)}` : '—'}</TableCell>
              <TableCell><Button size="small" onClick={() => setShown(shown === v.id ? null : v.id)}>{shown === v.id ? 'Hide changes' : 'Changes'}</Button></TableCell>
            </TableRow>
            {shown === v.id && <TableRow><TableCell colSpan={5}><DiffLines id={v.id} /></TableCell></TableRow>}
          </Fragment>
        ))}
      </TableBody>
    </Table>
  )
}

export function MappingTable({ mappings, decide }: { mappings: MappingView[]; decide?: boolean }) {
  const access = useAccess()
  const invalidate = useInvalidate()
  const [rejecting, setRejecting] = useState<MappingView | null>(null)
  const [why, setWhy] = useState('')
  const act = useMutation({
    mutationFn: async ({ m, what, comment }: { m: MappingView; what: 'approve' | 'reject' | 'remove'; comment?: string }) => {
      if (what === 'approve') await registry.approveMapping(m.kind, m.id, comment)
      else if (what === 'reject') await registry.rejectMapping(m.kind, m.id, comment ?? '')
      else await registry.removeMapping(m.kind, m.id)
    },
    onSuccess: invalidate,
  })
  return (
    <>
      <ErrorSummary error={act.error} />
      <Table size="small" aria-label="Mappings">
        <TableHead><TableRow><TableCell>Discovered</TableCell>{decide && <TableCell>Canonical</TableCell>}<TableCell>Repository</TableCell>
          <TableCell>Mapping</TableCell><TableCell>Status</TableCell><TableCell /></TableRow></TableHead>
        <TableBody>
          {mappings.map((m) => (
            <TableRow key={m.id}>
              <TableCell>
                {m.discovered ? <Link component={RouterLink} sx={mono}
                  to={m.kind === 'FIELD' ? `/intel/fields/${m.discovered.id}` : `/intel/objects/${m.discovered.id}`}>
                  {m.kind === 'FIELD' ? `${m.discovered.objectName}.${m.discovered.name}` : m.discovered.name}</Link> : '—'}
                {m.discovered?.removed && <Typography component="span" variant="caption" color="text.secondary"> (removed)</Typography>}
              </TableCell>
              {decide && <TableCell><Link component={RouterLink} to={`/intel/registry/${kindPath(m.kind)}/${m.canonicalId}`} sx={mono}>{m.canonicalName}</Link></TableCell>}
              <TableCell>{m.discovered?.repositoryName}</TableCell>
              <TableCell>{m.mappingType.toLowerCase()}{m.transformation ? `: ${m.transformation}` : ''}</TableCell>
              <TableCell>
                <Tooltip title={m.decisionComment ?? ''}><span>{m.status.toLowerCase()}{m.decidedBy ? ` by ${m.decidedBy}` : ''}</span></Tooltip>
              </TableCell>
              <TableCell align="right">
                {decide && m.status === 'PROPOSED' && access.can('CANONICAL_APPROVE') && (
                  <>
                    <Button size="small" onClick={() => act.mutate({ m, what: 'approve' })}>Approve</Button>
                    <Button size="small" color="error" onClick={() => { setWhy(''); setRejecting(m) }}>Reject</Button>
                  </>
                )}
                {!decide && access.can('CANONICAL_EDIT') && (m.status !== 'APPROVED' || access.can('CANONICAL_APPROVE')) && (
                  <IconButton size="small" aria-label="Remove mapping" onClick={() => act.mutate({ m, what: 'remove' })}><DeleteOutlinedIcon fontSize="small" /></IconButton>
                )}
              </TableCell>
            </TableRow>
          ))}
          {!mappings.length && <TableRow><TableCell colSpan={6}><Typography variant="body2" color="text.secondary" sx={{ py: 1 }}>No mappings.</Typography></TableCell></TableRow>}
        </TableBody>
      </Table>
      {rejecting && (
        <Dialog open onClose={() => setRejecting(null)} maxWidth="sm" fullWidth>
          <DialogTitle>Reject this mapping?</DialogTitle>
          <DialogContent>
            <Typography variant="body2" sx={{ mb: 2 }}>
              {rejecting.discovered?.objectName}.{rejecting.discovered?.name} → {rejecting.canonicalName}
            </Typography>
            <TextField fullWidth size="small" label="Why" value={why} onChange={(e) => setWhy(e.target.value)} autoFocus />
          </DialogContent>
          <DialogActions>
            <Button onClick={() => setRejecting(null)}>Cancel</Button>
            <Button color="error" variant="contained" disabled={!why.trim()}
              onClick={() => { act.mutate({ m: rejecting, what: 'reject', comment: why }); setRejecting(null) }}>Reject</Button>
          </DialogActions>
        </Dialog>
      )}
    </>
  )
}

// ================================================================== a canonical field or object

export function RegistryDetailPage({ kind }: { kind: Kind }) {
  const { id = '' } = useParams()
  // Lineage and impact show repository content.
  const intel = useAccess().can('INTEL_VIEW')
  const location = useLocation()
  const notes = (location.state as { notes?: string[] } | null)?.notes ?? []
  const detail = useQuery({ queryKey: registryKeys.detail(kind, id), queryFn: () => registry.detail(kind, id) })
  const invalidate = useInvalidate()
  const [tab, setTab] = useState('definition')
  const [editing, setEditing] = useState(false)
  const d = detail.data
  const openApi = useQuery({ queryKey: registryKeys.openApi(id), queryFn: () => registry.openApi(id), enabled: kind === 'OBJECT' && tab === 'openapi' && !!d?.summary.currentVersion })
  return (
    <>
      <IntelHeader title={d ? d.summary.name : kind === 'FIELD' ? 'Canonical field' : 'Canonical object'}
        subtitle={d ? `${kind === 'FIELD' ? 'Canonical field' : 'Canonical object'}${d.summary.domainName ? ` in ${d.summary.domainName}` : ''}` : undefined}
        actions={(
          <Stack direction="row" spacing={1}>
            {intel && <Button component={RouterLink} to={lineageLink(kind === 'FIELD' ? 'CANONICAL_FIELD' : 'CANONICAL_OBJECT', id)}>Lineage</Button>}
            {intel && d?.open && <Button component={RouterLink} to={`/intel/impact?kind=version&id=${d.open.id}`}>Impact of v{d.open.version}</Button>}
            <Button component={RouterLink} to={`/intel/registry/${kindPath(kind)}`}>All canonical {kind === 'FIELD' ? 'fields' : 'objects'}</Button>
          </Stack>
        )} />
      <Box sx={{ p: 3 }}>
        <ErrorSummary error={detail.error} />
        {notes.length > 0 && (
          <Alert severity="info" sx={{ mb: 2 }}>
            <b>Drafted from the repositories.</b>
            <Box component="ul" sx={{ m: 0, pl: 2.5 }}>{notes.map((n) => <li key={n}>{n}</li>)}</Box>
          </Alert>
        )}
        {d && (
          <Stack spacing={2}>
            <Lifecycle detail={d} onEdit={() => setEditing(true)} />
            <Tabs value={tab} onChange={(_, t) => setTab(t)}>
              <Tab value="definition" label="Definition" />
              <Tab value="versions" label={`Versions (${d.versions.length})`} />
              <Tab value="mappings" label={`Mappings (${d.mappings.length})`} />
              <Tab value="used" label={`Used in (${d.usedIn.length + d.projects.length})`} />
              {kind === 'OBJECT' && <Tab value="openapi" label="OpenAPI" />}
            </Tabs>
            {tab === 'definition' && (
              <Stack direction={{ xs: 'column', lg: 'row' }} spacing={2}>
                {d.current && <VersionPanel title="Approved" v={d.current} />}
                {d.open && <VersionPanel title={d.current ? 'Next version' : 'Draft'} v={d.open} />}
              </Stack>
            )}
            {tab === 'versions' && <Paper variant="outlined"><History versions={d.versions} /></Paper>}
            {tab === 'mappings' && (
              <Paper variant="outlined">
                {d.mappingsHidden ? <Alert severity="info">Mappings show repository content: they need permission to view repository intelligence.</Alert>
                  : <MappingTable mappings={d.mappings} />}
              </Paper>
            )}
            {tab === 'used' && (
              <Paper variant="outlined" sx={{ p: 2 }}>
                {d.usedIn.length === 0 && d.projects.length === 0 && <Typography variant="body2" color="text.secondary">Not used yet.</Typography>}
                {d.usedIn.map((u) => (
                  <Typography key={`${u.objectId}-${u.version}`} variant="body2">
                    Canonical object <Link component={RouterLink} to={`/intel/registry/objects/${u.objectId}`}>{u.objectName}</Link> v{u.version} ({u.status.toLowerCase()})
                  </Typography>
                ))}
                {d.projects.map((p) => (
                  <Typography key={`${p.projectId}-${p.payloadName}`} variant="body2">
                    Project <Link component={RouterLink} to={`/projects/${p.projectId}`}>{p.projectName}</Link>: {p.payloadName} (v{p.version})
                  </Typography>
                ))}
              </Paper>
            )}
            {tab === 'openapi' && (
              <Paper variant="outlined" sx={{ p: 2 }}>
                {!d.summary.currentVersion ? <Typography variant="body2" color="text.secondary">Shown once a version is approved.</Typography> : (
                  <>
                    <Typography variant="body2" color="text.secondary" sx={{ mb: 1 }}>
                      v{d.summary.currentVersion} as standalone OpenAPI components: {openApi.data?.schemas.join(', ')}. Nothing refers outside them.
                    </Typography>
                    <ErrorSummary error={openApi.error} />
                    <Box component="pre" sx={{ ...mono, m: 0, p: 1.5, bgcolor: 'background.default', overflow: 'auto', maxHeight: 520 }}>{openApi.data?.yaml}</Box>
                  </>
                )}
              </Paper>
            )}
          </Stack>
        )}
      </Box>
      {editing && d && (kind === 'FIELD'
        ? <FieldDialog detail={d} onClose={() => setEditing(false)} onSaved={invalidate} />
        : <ObjectDialog detail={d} onClose={() => setEditing(false)} onSaved={invalidate} />)}
    </>
  )
}

// ================================================================== history and approvals

export function VersionsPage() {
  const navigate = useNavigate()
  const [f, set] = useFilters({ status: '', kind: '' })
  const list = useQuery({ queryKey: registryKeys.versions(f.status, f.kind), queryFn: () => registry.versions(f.status || undefined, f.kind || undefined) })
  return (
    <>
      <IntelHeader title="Versions" subtitle="Every version of every canonical field and object, latest change first. Approved versions never change." />
      <Box sx={{ p: 3 }}>
        <Stack direction="row" spacing={1.5} sx={{ mb: 2 }}>
          <TextField select size="small" label="Status" value={f.status} onChange={(e) => set({ status: e.target.value })} sx={{ width: 200 }}
            slotProps={{ select: { displayEmpty: true }, inputLabel: { shrink: true } }}>
            <MenuItem value="">Any</MenuItem>
            {(Object.keys(VERSION_STATUS_LABEL) as VersionStatus[]).map((s) => <MenuItem key={s} value={s}>{VERSION_STATUS_LABEL[s]}</MenuItem>)}
          </TextField>
          <TextField select size="small" label="Kind" value={f.kind} onChange={(e) => set({ kind: e.target.value })} sx={{ width: 160 }}
            slotProps={{ select: { displayEmpty: true }, inputLabel: { shrink: true } }}>
            <MenuItem value="">Any</MenuItem><MenuItem value="FIELD">Fields</MenuItem><MenuItem value="OBJECT">Objects</MenuItem>
          </TextField>
        </Stack>
        <ErrorSummary error={list.error} />
        <Paper variant="outlined">
          <Table size="small" aria-label="All versions">
            <TableHead><TableRow><TableCell>Name</TableCell><TableCell>Kind</TableCell><TableCell>Version</TableCell><TableCell>Change</TableCell>
              <TableCell>Made by</TableCell><TableCell>Decided by</TableCell></TableRow></TableHead>
            <TableBody>
              {list.data?.map((v) => (
                <TableRow key={v.id} hover sx={{ cursor: 'pointer' }} onClick={() => navigate(`/intel/registry/${kindPath(v.kind)}/${v.subjectId}`)}>
                  <TableCell sx={{ ...mono, fontWeight: 600 }}>{v.name}</TableCell>
                  <TableCell>{v.kind === 'FIELD' ? 'field' : 'object'}</TableCell>
                  <TableCell><VersionChip status={v.status} version={v.version} /></TableCell>
                  <TableCell>{v.changeNote ?? '—'}</TableCell>
                  <TableCell>{v.createdBy}, {when(v.createdAt)}</TableCell>
                  <TableCell>{v.decidedBy ? `${v.decidedBy}, ${when(v.decidedAt)}` : '—'}</TableCell>
                </TableRow>
              ))}
            </TableBody>
          </Table>
        </Paper>
      </Box>
    </>
  )
}

function QueueItem({ v }: { v: VersionSummary }) {
  const access = useAccess()
  const invalidate = useInvalidate()
  const [comment, setComment] = useState('')
  const view = useQuery({ queryKey: ['canonical', 'version', v.id], queryFn: () => registry.version(v.id) })
  const act = useMutation({
    mutationFn: (what: 'approve' | 'reject') => (what === 'approve' ? registry.approve(v.id, comment) : registry.reject(v.id, comment)),
    onSuccess: invalidate,
  })
  const blocked = view.data?.approveBlockedBy
  return (
    <Paper variant="outlined" sx={{ p: 2 }} component="section" aria-label={`${v.name} v${v.version}`}>
      <Stack spacing={1}>
        <Stack direction="row" spacing={1} sx={{ alignItems: 'center', flexWrap: 'wrap' }}>
          <Link component={RouterLink} to={`/intel/registry/${kindPath(v.kind)}/${v.subjectId}`} sx={{ ...mono, fontWeight: 600, fontSize: 15 }}>{v.name}</Link>
          <Typography variant="body2" color="text.secondary">
            {v.kind === 'FIELD' ? 'field' : 'object'} v{v.version}{v.domainName ? ` · ${v.domainName}` : ''} · submitted by {v.submittedBy}, {when(v.submittedAt)}
            {v.proposedMappings ? ` · ${v.proposedMappings} mapping(s) approved with it` : ''}
          </Typography>
          {access.can('INTEL_VIEW') && <Link component={RouterLink} to={`/intel/impact?kind=version&id=${v.id}`} variant="body2">Impact</Link>}
        </Stack>
        {v.changeNote && <Typography variant="body2">“{v.changeNote}”</Typography>}
        <DiffLines id={v.id} />
        {blocked && <Alert severity="info">{blocked}.</Alert>}
        {access.can('CANONICAL_APPROVE') && (
          <Stack direction="row" spacing={1} sx={{ alignItems: 'center' }}>
            <TextField size="small" label="Comment" value={comment} onChange={(e) => setComment(e.target.value)} sx={{ flex: 1 }}
              helperText="Required to reject" />
            <Button variant="contained" color="success" disabled={act.isPending || !!blocked} onClick={() => act.mutate('approve')}>Approve</Button>
            <Button variant="outlined" color="error" disabled={act.isPending} onClick={() => act.mutate('reject')}>Reject</Button>
          </Stack>
        )}
        <ErrorSummary error={act.error} />
      </Stack>
    </Paper>
  )
}

export function ApprovalQueuePage() {
  const queue = useQuery({ queryKey: registryKeys.queue, queryFn: registry.queue })
  return (
    <>
      <IntelHeader title="Approval queue"
        subtitle="Canonical versions and mappings waiting for a decision, oldest first. Nobody approves what they submitted; approved versions never change." />
      <Box sx={{ p: 3 }}>
        <ErrorSummary error={queue.error} />
        <Typography variant="h6" component="h2" sx={{ mb: 1 }}>Definitions ({queue.data?.versions.length ?? 0})</Typography>
        <Stack spacing={2} sx={{ mb: 3 }}>
          {queue.data?.versions.map((v) => <QueueItem key={v.id} v={v} />)}
          {queue.data && !queue.data.versions.length && <Typography variant="body2" color="text.secondary">Nothing waiting.</Typography>}
        </Stack>
        <Typography variant="h6" component="h2" sx={{ mb: 1 }}>Mappings ({queue.data?.mappings.length ?? 0})</Typography>
        <Paper variant="outlined"><MappingTable mappings={queue.data?.mappings ?? []} decide /></Paper>
      </Box>
    </>
  )
}

// ================================================================== the canonical object selector

/** Where the person can change a project: their working copy when a change is open, else the project itself. */
function target(p: Project) {
  return p.openChange?.draftId && !p.draft ? p.openChange.draftId : p.id
}

export function CanonicalSelectorPage() {
  const projects = useProjects().data?.filter((p) => !p.library) ?? []
  const [f, set] = useFilters({ projectId: '', q: '' })
  const project = projects.find((p) => p.id === f.projectId)
  const projectId = project ? target(project) : ''
  const can = useAccess().can('OBJECT_EDIT')
  const invalidate = useInvalidate()
  const client = useQueryClient()
  const objects = useQuery({ queryKey: registryKeys.list('OBJECT', { q: f.q, status: 'APPROVED' }),
    queryFn: () => registry.list('OBJECT', { q: f.q || undefined, status: 'APPROVED' }), placeholderData: (p) => p })
  const refs = useQuery({ queryKey: registryKeys.references(projectId), queryFn: () => registry.references(projectId), enabled: !!projectId })
  const [preview, setPreview] = useState<Summary | null>(null)
  const [result, setResult] = useState<string | null>(null)
  const [overwrite, setOverwrite] = useState<{ id: string; name: string | null } | null>(null)
  const done = (r: { created: string[]; updated: string[]; kept: string[] }) => {
    setResult([r.created.length && `Added ${r.created.join(', ')}`, r.updated.length && `updated ${r.updated.join(', ')}`,
      r.kept.length && `kept ${r.kept.join(', ')} (already at the right version)`].filter(Boolean).join('; ') + '.')
    invalidate()
    client.invalidateQueries({ queryKey: ['projects', projectId] })
  }
  const use = useMutation({ mutationFn: (s: Summary) => registry.use(projectId, s.id), onSuccess: done })
  const update = useMutation({ mutationFn: ({ id, force }: { id: string; force: boolean }) => registry.updateReference(projectId, id, force), onSuccess: done })
  const unlink = useMutation({ mutationFn: (id: string) => registry.unlink(projectId, id), onSuccess: () => { setResult(null); invalidate() } })
  const usedIds = new Set(refs.data?.map((r) => r.canonicalObjectId))
  return (
    <>
      <IntelHeader title="Canonical object selector"
        subtitle="Use approved canonical objects in a project's specification. Each becomes a project object pinned to its version: a standalone OpenAPI component." />
      <Box sx={{ p: 3 }}>
        <Stack direction="row" spacing={1.5} sx={{ mb: 2, flexWrap: 'wrap', rowGap: 1.5 }}>
          <TextField select size="small" label="Project" value={f.projectId} onChange={(e) => { setResult(null); set({ projectId: e.target.value }) }}
            sx={{ width: 300 }} slotProps={{ select: { displayEmpty: true }, inputLabel: { shrink: true } }}>
            <MenuItem value="">Choose a project</MenuItem>
            {projects.map((p) => <MenuItem key={p.id} value={p.id}>{p.name}{p.draft ? ' (working copy)' : p.openChange?.draftId ? ' (your working copy)' : ''}</MenuItem>)}
          </TextField>
          <TextField size="small" label="Search" value={f.q} onChange={(e) => set({ q: e.target.value })} sx={{ width: 240 }} />
        </Stack>
        {result && <Alert severity="success" sx={{ mb: 2 }} onClose={() => setResult(null)}>{result}</Alert>}
        <ErrorSummary error={use.error ?? update.error ?? unlink.error ?? refs.error} />
        <Stack direction={{ xs: 'column', lg: 'row' }} spacing={2} sx={{ alignItems: 'flex-start' }}>
          <Paper variant="outlined" sx={{ flex: 1, minWidth: 0 }}>
            <Table size="small" aria-label="Approved canonical objects">
              <TableHead><TableRow><TableCell>Canonical object</TableCell><TableCell>Domain</TableCell><TableCell>Version</TableCell><TableCell /></TableRow></TableHead>
              <TableBody>
                {objects.data?.map((s) => (
                  <TableRow key={s.id} selected={preview?.id === s.id}>
                    <TableCell>
                      <Link component="button" onClick={() => setPreview(s)} sx={{ ...mono, fontWeight: 600 }}>{s.name}</Link>
                      {s.description && <Typography variant="caption" color="text.secondary" component="div">{s.description}</Typography>}
                    </TableCell>
                    <TableCell>{s.domainName ?? '—'}</TableCell>
                    <TableCell>v{s.currentVersion}</TableCell>
                    <TableCell align="right">
                      {projectId && can && (usedIds.has(s.id) ? <Typography variant="body2" color="text.secondary">in the project</Typography>
                        : <Button size="small" variant="outlined" disabled={use.isPending} onClick={() => use.mutate(s)}>Use in project</Button>)}
                    </TableCell>
                  </TableRow>
                ))}
                {objects.data && !objects.data.length && (
                  <TableRow><TableCell colSpan={4}><Typography variant="body2" color="text.secondary" sx={{ py: 2 }}>No approved canonical objects.</Typography></TableCell></TableRow>
                )}
              </TableBody>
            </Table>
          </Paper>
          <Box sx={{ width: { xs: '100%', lg: 460 } }}>
            {projectId && (
              <Paper variant="outlined" sx={{ mb: 2 }}>
                <Typography variant="subtitle2" sx={{ px: 2, pt: 1.5 }}>In {project?.name}</Typography>
                <Table size="small" aria-label="Canonical objects in the project">
                  <TableBody>
                    {refs.data?.map((r) => (
                      <TableRow key={r.id}>
                        <TableCell>
                          <Typography sx={{ ...mono, fontWeight: 600 }}>{r.payloadName}</Typography>
                          <Typography variant="caption" color="text.secondary">
                            v{r.version}{r.updateAvailable ? ` · v${r.latestVersion} approved since` : ''}{r.modified ? ' · changed in the project' : ''}
                          </Typography>
                        </TableCell>
                        <TableCell align="right">
                          {can && r.updateAvailable && (
                            <Button size="small" onClick={() => (r.modified ? setOverwrite({ id: r.id, name: r.payloadName })
                              : update.mutate({ id: r.id, force: false }))}>Update to v{r.latestVersion}</Button>
                          )}
                          {can && <Button size="small" color="inherit" onClick={() => unlink.mutate(r.id)}>Unlink</Button>}
                        </TableCell>
                      </TableRow>
                    ))}
                    {refs.data && !refs.data.length && <TableRow><TableCell><Typography variant="body2" color="text.secondary">None yet.</Typography></TableCell></TableRow>}
                  </TableBody>
                </Table>
                <Typography variant="caption" color="text.secondary" sx={{ display: 'block', px: 2, pb: 1.5 }}>
                  Unlinking keeps the object in the project as its own. With four-eyes approval, changes to a live project need a change open on it.
                </Typography>
              </Paper>
            )}
            {preview && <SelectorPreview s={preview} />}
          </Box>
        </Stack>
      </Box>
      {overwrite && (
        <ConfirmDialog open title={`Replace the project's changes to ${overwrite.name}?`} confirmLabel="Update" onClose={() => setOverwrite(null)}
          onConfirm={() => { update.mutate({ id: overwrite.id, force: true }); setOverwrite(null) }}>
          {overwrite.name} was changed in this project since it was copied. Updating replaces it with the approved version.
        </ConfirmDialog>
      )}
    </>
  )
}

function SelectorPreview({ s }: { s: Summary }) {
  const openApi = useQuery({ queryKey: registryKeys.openApi(s.id), queryFn: () => registry.openApi(s.id) })
  return (
    <Paper variant="outlined" sx={{ p: 2 }} component="section" aria-label={`${s.name} preview`}>
      <Typography variant="subtitle2">{s.name} v{s.currentVersion}</Typography>
      <Typography variant="caption" color="text.secondary">Brings {openApi.data?.schemas.join(', ')}</Typography>
      <ErrorSummary error={openApi.error} />
      <Box component="pre" sx={{ ...mono, m: 0, mt: 1, p: 1.5, bgcolor: 'background.default', overflow: 'auto', maxHeight: 420 }}>{openApi.data?.yaml}</Box>
    </Paper>
  )
}

// ================================================================== drafting from the analysis

/** Drafts a canonical object from a discovered object (the workbench's recommendation), then opens it. */
export function DraftObjectButton({ discoveredObjectId, name }: { discoveredObjectId: string; name: string }) {
  const navigate = useNavigate()
  const access = useAccess()
  const draft = useMutation({
    mutationFn: () => registry.objectFromWorkbench(discoveredObjectId),
    onSuccess: (r) => navigate(`/intel/registry/objects/${r.detail.summary.id}`, { state: { notes: r.notes } }),
  })
  if (!access.can('CANONICAL_EDIT') || !access.can('INTEL_VIEW')) return null
  return (
    <Stack spacing={1}>
      <Button variant="contained" disabled={draft.isPending} onClick={() => draft.mutate()}>Draft canonical {name}</Button>
      <ErrorSummary error={draft.error} />
    </Stack>
  )
}

/** Drafts a canonical field from chosen discovered fields, then opens it. */
export function DraftFieldButton({ fieldIds, label }: { fieldIds: string[]; label: string }) {
  const navigate = useNavigate()
  const access = useAccess()
  const draft = useMutation({
    mutationFn: () => registry.fieldFromDiscovered(fieldIds),
    onSuccess: (r) => navigate(`/intel/registry/fields/${r.detail.summary.id}`, { state: { notes: r.notes } }),
  })
  if (!access.can('CANONICAL_EDIT')) return null
  return (
    <>
      <Button size="small" disabled={draft.isPending || fieldIds.length === 0} onClick={() => draft.mutate()}>{label}</Button>
      {draft.error ? <ErrorSummary error={draft.error} /> : null}
    </>
  )
}
