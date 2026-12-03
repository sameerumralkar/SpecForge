import { useState } from 'react'
import {
  Alert, Autocomplete, Box, Button, Card, CardContent, Checkbox, Chip, IconButton, MenuItem, Stack, Table, TableBody, TableCell, TableHead,
  TableRow, TextField, Tooltip, Typography,
} from '@mui/material'
import AddIcon from '@mui/icons-material/Add'
import ArrowUpwardIcon from '@mui/icons-material/ArrowUpward'
import ArrowDownwardIcon from '@mui/icons-material/ArrowDownward'
import DeleteOutlinedIcon from '@mui/icons-material/DeleteOutlined'
import { api } from '../../api/client'
import { usePayloads } from '../../api/hooks'
import type { ColumnDef, ColumnType, DbTable, OnDelete, TableDef } from '../../api/types'
import { EditorHeader } from '../EditorHeader'
import { ErrorSummary } from '../ErrorSummary'
import { ConfirmDialog } from '../ConfirmDialog'
import { UnsavedChangesGuard } from '../UnsavedChangesGuard'
import { VersionChip } from '../versions/VersionChip'
import { errorText } from '../../lib/errors'
import { useDraft } from '../../lib/useDraft'

export const COLUMN_TYPES: ColumnType[] = ['VARCHAR', 'CHAR', 'TEXT', 'SMALLINT', 'INTEGER', 'BIGINT', 'DECIMAL', 'BOOLEAN', 'DATE', 'TIME',
  'TIMESTAMP', 'UUID', 'BLOB', 'JSON']
const SIZED: ColumnType[] = ['VARCHAR', 'CHAR', 'DECIMAL']

const toDef = (t: DbTable): TableDef => ({
  name: t.name, description: t.description ?? '', object: t.object ?? '',
  columns: t.columns.map((c) => ({ ...c, defaultValue: c.defaultValue ?? '', description: c.description ?? '', field: c.field ?? '',
    references: c.references ?? '', referencesColumn: c.referencesColumn ?? '', onDelete: c.onDelete ?? 'NO_ACTION' })),
  indexes: t.indexes.map((i) => ({ name: i.name ?? '', columns: i.columns, unique: !!i.unique })),
})

/** Empty strings back to null, so "not set" is not saved as "". */
const clean = (d: TableDef): TableDef => ({
  ...d, description: d.description || null, object: d.object || null,
  columns: d.columns.map((c) => ({ ...c, defaultValue: c.defaultValue || null, description: c.description || null, field: c.field || null,
    references: c.references || null, referencesColumn: c.references ? c.referencesColumn || null : null,
    onDelete: c.references && c.onDelete !== 'NO_ACTION' ? c.onDelete : null })),
  indexes: d.indexes.map((i) => ({ ...i, name: i.name || null })),
})

/**
 * One table: its columns (type, size, required, primary key, unique, default, the object field it stores, and a link to
 * another table), and its indexes.
 */
export function TableEditor({ projectId, table, tables, onSaved, onDeleted }: {
  projectId: string
  table: DbTable
  tables: DbTable[]
  onSaved: () => Promise<void>
  onDeleted: () => void
}) {
  const payloads = usePayloads(projectId)
  const { draft, setDraft, dirty, saved, reset } = useDraft(toDef(table))
  const [error, setError] = useState<unknown>(null)
  const [saving, setSaving] = useState(false)
  const [deleting, setDeleting] = useState(false)
  const object = payloads.data?.find((p) => p.name === draft.object)
  const err = (f: string) => errorText(error, f)
  const setColumn = (i: number, c: Partial<ColumnDef>) => setDraft({ ...draft, columns: draft.columns.map((x, j) => (j === i ? { ...x, ...c } : x)) })
  const moveColumn = (i: number, by: number) => {
    const next = [...draft.columns]
    const [c] = next.splice(i, 1)
    next.splice(i + by, 0, c)
    setDraft({ ...draft, columns: next })
  }
  const columnNames = draft.columns.map((c) => c.name).filter(Boolean)

  const save = async () => {
    setSaving(true)
    try {
      const updated = await api.updateTable(projectId, table.id, clean(draft))
      saved(toDef(updated))
      setError(null)
      await onSaved()
    } catch (e) {
      setError(e)
    } finally {
      setSaving(false)
    }
  }

  return (
    <>
      <UnsavedChangesGuard dirty={dirty} />
      <EditorHeader title={table.name} chips={<VersionChip projectId={projectId} kind="TABLE" itemKey={table.name} />}
        subtitle={table.referencedBy.length ? `Linked from ${table.referencedBy.join(', ')}` : 'Table'}
        dirty={dirty} saving={saving} onSave={save} onDiscard={() => { reset(); setError(null) }}
        actions={<Button color="error" onClick={() => setDeleting(true)}>Delete…</Button>} />
      <Box sx={{ p: 3 }}>
        <ErrorSummary error={error} />
        <Card variant="outlined" sx={{ mb: 2 }}>
          <CardContent>
            <Stack direction="row" spacing={2}>
              <TextField label="Table name" value={draft.name} onChange={(e) => setDraft({ ...draft, name: e.target.value })} sx={{ width: 260 }}
                error={!!err('name')} helperText={err('name') ?? 'e.g. qr_code'} slotProps={{ htmlInput: { style: { fontFamily: 'monospace' } } }} />
              <TextField select label="Stores the object" value={draft.object ?? ''} sx={{ width: 260 }}
                onChange={(e) => setDraft({ ...draft, object: e.target.value })} error={!!err('object')}
                helperText={err('object') ?? 'The generated entity for it uses this table'}>
                <MenuItem value=""><em>None</em></MenuItem>
                {(payloads.data ?? []).map((p) => <MenuItem key={p.id} value={p.name}>{p.name}</MenuItem>)}
              </TextField>
              <TextField label="Description" value={draft.description ?? ''} onChange={(e) => setDraft({ ...draft, description: e.target.value })} sx={{ flex: 1 }} />
            </Stack>
          </CardContent>
        </Card>

        <Card variant="outlined" sx={{ mb: 2 }}>
          <CardContent>
            <Stack direction="row" sx={{ alignItems: 'center', mb: 1 }}>
              <Typography variant="subtitle1" sx={{ fontWeight: 600, flex: 1 }}>Columns</Typography>
              <Button size="small" startIcon={<AddIcon />} onClick={() => setDraft({ ...draft, columns: [...draft.columns,
                { name: '', type: 'VARCHAR', length: 255, nullable: true, primaryKey: false, unique: false, defaultValue: '', description: '', field: '',
                  references: '', referencesColumn: '', onDelete: 'NO_ACTION' }] })}>Add a column</Button>
            </Stack>
            {err('columns') && <Alert severity="error" sx={{ mb: 1 }}>{err('columns')}</Alert>}
            <Box sx={{ overflowX: 'auto' }}>
              <Table size="small" aria-label="Columns" sx={{ '& td': { px: 0.5, verticalAlign: 'top' }, minWidth: 1250 }}>
                <TableHead>
                  <TableRow>
                    <TableCell>Name</TableCell>
                    <TableCell>Type</TableCell>
                    <TableCell>Size</TableCell>
                    <TableCell align="center">Key</TableCell>
                    <TableCell align="center">Required</TableCell>
                    <TableCell align="center">Unique</TableCell>
                    <TableCell>Default</TableCell>
                    <TableCell>Stores field</TableCell>
                    <TableCell>Links to</TableCell>
                    <TableCell>Description</TableCell>
                    <TableCell />
                  </TableRow>
                </TableHead>
                <TableBody>
                  {draft.columns.map((c, i) => {
                    const at = `columns[${i}]`
                    const target = tables.find((t) => t.name.toLowerCase() === (c.references ?? '').toLowerCase())
                    return (
                      <TableRow key={i}>
                        <TableCell sx={{ minWidth: 150 }}>
                          <TextField size="small" fullWidth value={c.name} onChange={(e) => setColumn(i, { name: e.target.value })} error={!!err(`${at}.name`)}
                            helperText={err(`${at}.name`)} slotProps={{ htmlInput: { 'aria-label': `Column ${i + 1} name`, style: { fontFamily: 'monospace' } } }} />
                        </TableCell>
                        <TableCell sx={{ width: 130 }}>
                          <TextField select size="small" fullWidth value={c.type} error={!!err(`${at}.type`)}
                            onChange={(e) => {
                              const type = e.target.value as ColumnType
                              setColumn(i, { type, length: type === 'VARCHAR' ? (c.length ?? 255) : type === 'CHAR' ? (c.length ?? 1) : type === 'DECIMAL' ? 19 : null,
                                scale: type === 'DECIMAL' ? (c.scale ?? 2) : null })
                            }}
                            slotProps={{ htmlInput: { 'aria-label': `Column ${i + 1} type` } }}>
                            {COLUMN_TYPES.map((t) => <MenuItem key={t} value={t}>{t}</MenuItem>)}
                          </TextField>
                        </TableCell>
                        <TableCell sx={{ width: 130 }}>
                          {SIZED.includes(c.type) && (
                            <Stack direction="row" spacing={0.5}>
                              <TextField size="small" type="number" value={c.length ?? ''} onChange={(e) => setColumn(i, { length: e.target.value === '' ? null : Number(e.target.value) })}
                                error={!!err(`${at}.length`)} helperText={err(`${at}.length`)} slotProps={{ htmlInput: { 'aria-label': `Column ${i + 1} size` } }} />
                              {c.type === 'DECIMAL' && <TextField size="small" type="number" value={c.scale ?? ''} onChange={(e) => setColumn(i, { scale: e.target.value === '' ? null : Number(e.target.value) })}
                                error={!!err(`${at}.scale`)} slotProps={{ htmlInput: { 'aria-label': `Column ${i + 1} scale` } }} />}
                            </Stack>
                          )}
                        </TableCell>
                        <TableCell align="center"><Checkbox size="small" checked={!!c.primaryKey} onChange={(e) => setColumn(i, { primaryKey: e.target.checked, ...(e.target.checked ? { nullable: false } : {}) })}
                          slotProps={{ input: { 'aria-label': `Column ${i + 1} is the primary key` } }} /></TableCell>
                        <TableCell align="center"><Checkbox size="small" checked={!!c.primaryKey || c.nullable === false} disabled={!!c.primaryKey}
                          onChange={(e) => setColumn(i, { nullable: !e.target.checked })} slotProps={{ input: { 'aria-label': `Column ${i + 1} is required` } }} /></TableCell>
                        <TableCell align="center"><Checkbox size="small" checked={!!c.unique} disabled={!!c.primaryKey} onChange={(e) => setColumn(i, { unique: e.target.checked })}
                          slotProps={{ input: { 'aria-label': `Column ${i + 1} is unique` } }} /></TableCell>
                        <TableCell sx={{ width: 110 }}>
                          <TextField size="small" fullWidth value={c.defaultValue ?? ''} placeholder="none" onChange={(e) => setColumn(i, { defaultValue: e.target.value })}
                            slotProps={{ htmlInput: { 'aria-label': `Column ${i + 1} default` } }} />
                        </TableCell>
                        <TableCell sx={{ width: 140 }}>
                          <TextField select size="small" fullWidth value={c.field ?? ''} disabled={!object} error={!!err(`${at}.field`)} helperText={err(`${at}.field`)}
                            onChange={(e) => setColumn(i, { field: e.target.value })} slotProps={{ htmlInput: { 'aria-label': `Column ${i + 1} stores field` } }}>
                            <MenuItem value=""><em>none</em></MenuItem>
                            {(object?.fields ?? []).filter((f) => f.type !== 'OBJECT' && f.type !== 'ARRAY').map((f) => <MenuItem key={f.name} value={f.name}>{f.name}</MenuItem>)}
                          </TextField>
                        </TableCell>
                        <TableCell sx={{ minWidth: 260 }}>
                          <Stack spacing={0.5}>
                            <TextField select size="small" fullWidth value={c.references ?? ''} error={!!err(`${at}.references`)} helperText={err(`${at}.references`)}
                              onChange={(e) => setColumn(i, { references: e.target.value, referencesColumn: '' })}
                              slotProps={{ htmlInput: { 'aria-label': `Column ${i + 1} links to table` } }}>
                              <MenuItem value=""><em>no link</em></MenuItem>
                              {tables.map((t) => <MenuItem key={t.id} value={t.name}>{t.name}</MenuItem>)}
                            </TextField>
                            {c.references && (
                              <Stack direction="row" spacing={0.5}>
                                <TextField select size="small" fullWidth value={c.referencesColumn ?? ''} error={!!err(`${at}.referencesColumn`)}
                                  helperText={err(`${at}.referencesColumn`)} onChange={(e) => setColumn(i, { referencesColumn: e.target.value })}
                                  slotProps={{ htmlInput: { 'aria-label': `Column ${i + 1} links to column` }, select: { displayEmpty: true } }}>
                                  <MenuItem value=""><em>its key</em></MenuItem>
                                  {(target?.columns ?? []).map((x) => <MenuItem key={x.name} value={x.name}>{x.name}</MenuItem>)}
                                </TextField>
                                <TextField select size="small" value={c.onDelete ?? 'NO_ACTION'} error={!!err(`${at}.onDelete`)} sx={{ width: 130 }}
                                  onChange={(e) => setColumn(i, { onDelete: e.target.value as OnDelete })} slotProps={{ htmlInput: { 'aria-label': `Column ${i + 1} on delete` } }}>
                                  <MenuItem value="NO_ACTION">no action</MenuItem>
                                  <MenuItem value="CASCADE">cascade</MenuItem>
                                  <MenuItem value="SET_NULL">set null</MenuItem>
                                  <MenuItem value="RESTRICT">restrict</MenuItem>
                                </TextField>
                              </Stack>
                            )}
                          </Stack>
                        </TableCell>
                        <TableCell sx={{ minWidth: 160 }}>
                          <TextField size="small" fullWidth value={c.description ?? ''} onChange={(e) => setColumn(i, { description: e.target.value })}
                            slotProps={{ htmlInput: { 'aria-label': `Column ${i + 1} description` } }} />
                        </TableCell>
                        <TableCell sx={{ whiteSpace: 'nowrap' }}>
                          <IconButton size="small" aria-label={`Move column ${i + 1} up`} disabled={i === 0} onClick={() => moveColumn(i, -1)}><ArrowUpwardIcon fontSize="small" /></IconButton>
                          <IconButton size="small" aria-label={`Move column ${i + 1} down`} disabled={i === draft.columns.length - 1} onClick={() => moveColumn(i, 1)}><ArrowDownwardIcon fontSize="small" /></IconButton>
                          <IconButton size="small" aria-label={`Remove column ${i + 1}`} onClick={() => setDraft({ ...draft, columns: draft.columns.filter((_, j) => j !== i) })}><DeleteOutlinedIcon fontSize="small" /></IconButton>
                        </TableCell>
                      </TableRow>
                    )
                  })}
                </TableBody>
              </Table>
            </Box>
          </CardContent>
        </Card>

        <Card variant="outlined">
          <CardContent>
            <Stack direction="row" sx={{ alignItems: 'center', mb: 1 }}>
              <Typography variant="subtitle1" sx={{ fontWeight: 600, flex: 1 }}>Indexes</Typography>
              <Button size="small" startIcon={<AddIcon />} onClick={() => setDraft({ ...draft, indexes: [...draft.indexes, { name: '', columns: [], unique: false }] })}>Add an index</Button>
            </Stack>
            {draft.indexes.length === 0 && <Typography variant="body2" color="text.secondary">None. Columns that link to another table are worth indexing.</Typography>}
            <Stack spacing={1}>
              {draft.indexes.map((ix, i) => (
                <Stack key={i} direction="row" spacing={1} sx={{ alignItems: 'flex-start' }}>
                  <Autocomplete multiple size="small" sx={{ flex: 1 }} options={columnNames} value={ix.columns}
                    onChange={(_, v) => setDraft({ ...draft, indexes: draft.indexes.map((x, j) => (j === i ? { ...x, columns: v } : x)) })}
                    renderValue={(v, getItemProps) => v.map((name, index) => <Chip size="small" label={name} {...getItemProps({ index })} key={name} />)}
                    renderInput={(params) => <TextField {...params} label="Indexed columns" error={!!err(`indexes[${i}].columns`)} helperText={err(`indexes[${i}].columns`)} />} />
                  <TextField size="small" label="Index name" placeholder="automatic" value={ix.name ?? ''} sx={{ width: 220 }}
                    onChange={(e) => setDraft({ ...draft, indexes: draft.indexes.map((x, j) => (j === i ? { ...x, name: e.target.value } : x)) })} />
                  <Tooltip title="Unique index"><Checkbox checked={!!ix.unique} slotProps={{ input: { 'aria-label': `Index ${i + 1} is unique` } }}
                    onChange={(e) => setDraft({ ...draft, indexes: draft.indexes.map((x, j) => (j === i ? { ...x, unique: e.target.checked } : x)) })} /></Tooltip>
                  <IconButton aria-label={`Remove index ${i + 1}`} onClick={() => setDraft({ ...draft, indexes: draft.indexes.filter((_, j) => j !== i) })}><DeleteOutlinedIcon fontSize="small" /></IconButton>
                </Stack>
              ))}
            </Stack>
          </CardContent>
        </Card>
      </Box>
      <ConfirmDialog open={deleting} title={`Delete the table ${table.name}?`} onClose={() => setDeleting(false)}
        onConfirm={async () => {
          setDeleting(false)
          try { await api.deleteTable(projectId, table.id); await onSaved(); onDeleted() } catch (e) { setError(e) }
        }}>
        Its columns, links and indexes go too. A table other tables or views use can't be deleted.
      </ConfirmDialog>
    </>
  )
}
