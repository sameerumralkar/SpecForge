import { useState } from 'react'
import {
  Autocomplete, Box, Button, Card, CardContent, IconButton, MenuItem, Stack, TextField, ToggleButton, ToggleButtonGroup, Typography,
} from '@mui/material'
import AddIcon from '@mui/icons-material/Add'
import DeleteOutlinedIcon from '@mui/icons-material/DeleteOutlined'
import { api } from '../../api/client'
import type { DbTable, DbView, ViewDef } from '../../api/types'
import { EditorHeader } from '../EditorHeader'
import { ErrorSummary } from '../ErrorSummary'
import { ConfirmDialog } from '../ConfirmDialog'
import { UnsavedChangesGuard } from '../UnsavedChangesGuard'
import { VersionChip } from '../versions/VersionChip'
import { errorText } from '../../lib/errors'
import { useDraft } from '../../lib/useDraft'

const toDef = (v: DbView): ViewDef => ({
  name: v.name, description: v.description ?? '', from: v.from ?? '', joins: v.joins,
  columns: v.columns.map((c) => ({ expression: c.expression, alias: c.alias ?? '' })), where: v.where ?? '', sql: v.sql ?? '',
})

/** A view: built from a table, its joins and the columns to show (and a condition), or written as a SELECT. */
export function ViewEditor({ projectId, view, tables, onSaved, onDeleted }: {
  projectId: string
  view: DbView
  tables: DbTable[]
  onSaved: () => Promise<void>
  onDeleted: () => void
}) {
  const { draft, setDraft, dirty, saved, reset } = useDraft(toDef(view))
  const [mode, setMode] = useState<'builder' | 'sql'>(view.sql ? 'sql' : 'builder')
  const [error, setError] = useState<unknown>(null)
  const [saving, setSaving] = useState(false)
  const [deleting, setDeleting] = useState(false)
  const err = (f: string) => errorText(error, f)
  const inView = [draft.from, ...draft.joins.map((j) => j.table)].filter(Boolean) as string[]
  const qualified = inView.flatMap((t) => (tables.find((x) => x.name === t)?.columns ?? []).map((c) => `${t}.${c.name}`))

  const save = async () => {
    setSaving(true)
    try {
      const body: ViewDef = mode === 'sql'
        ? { name: draft.name, description: draft.description || null, sql: draft.sql, joins: [], columns: [] }
        : { ...draft, description: draft.description || null, sql: null, where: draft.where || null,
          columns: draft.columns.map((c) => ({ expression: c.expression, alias: c.alias || null })) }
      const updated = await api.updateView(projectId, view.id, body)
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
      <EditorHeader title={view.name} chips={<VersionChip projectId={projectId} kind="VIEW" itemKey={view.name} />} subtitle="View"
        dirty={dirty} saving={saving} onSave={save} onDiscard={() => { reset(); setError(null) }}
        actions={<Button color="error" onClick={() => setDeleting(true)}>Delete…</Button>} />
      <Box sx={{ p: 3, maxWidth: 1200 }}>
        <ErrorSummary error={error} />
        <Card variant="outlined" sx={{ mb: 2 }}>
          <CardContent>
            <Stack direction="row" spacing={2} sx={{ alignItems: 'flex-start' }}>
              <TextField label="View name" value={draft.name} onChange={(e) => setDraft({ ...draft, name: e.target.value })} sx={{ width: 280 }}
                error={!!err('name')} helperText={err('name')} slotProps={{ htmlInput: { style: { fontFamily: 'monospace' } } }} />
              <TextField label="Description" value={draft.description ?? ''} onChange={(e) => setDraft({ ...draft, description: e.target.value })} sx={{ flex: 1 }} />
              <ToggleButtonGroup exclusive size="small" value={mode} onChange={(_, v) => v && setMode(v)} aria-label="How the view is written">
                <ToggleButton value="builder" sx={{ textTransform: 'none' }}>Build it</ToggleButton>
                <ToggleButton value="sql" sx={{ textTransform: 'none' }}>Write SQL</ToggleButton>
              </ToggleButtonGroup>
            </Stack>
          </CardContent>
        </Card>
        {mode === 'sql' ? (
          <TextField label="SELECT statement" fullWidth multiline minRows={8} value={draft.sql ?? ''} onChange={(e) => setDraft({ ...draft, sql: e.target.value })}
            error={!!err('sql')} helperText={err('sql') ?? 'Written as is into every database\'s DDL: use SQL all your databases accept'}
            slotProps={{ htmlInput: { style: { fontFamily: 'monospace', fontSize: 13 } } }} />
        ) : (
          <Card variant="outlined">
            <CardContent>
              <Stack spacing={2}>
                <TextField select label="From table" value={draft.from ?? ''} sx={{ width: 280 }} error={!!err('from')} helperText={err('from')}
                  onChange={(e) => setDraft({ ...draft, from: e.target.value })}>
                  {tables.map((t) => <MenuItem key={t.id} value={t.name}>{t.name}</MenuItem>)}
                </TextField>
                <Box>
                  <Stack direction="row" sx={{ alignItems: 'center' }}>
                    <Typography variant="subtitle2" sx={{ flex: 1 }}>Joins</Typography>
                    <Button size="small" startIcon={<AddIcon />} disabled={!draft.from}
                      onClick={() => setDraft({ ...draft, joins: [...draft.joins, { type: 'INNER', table: '', leftColumn: '', rightColumn: '' }] })}>Join a table</Button>
                  </Stack>
                  {draft.joins.map((j, i) => {
                    const at = `joins[${i}]`
                    const before = [draft.from, ...draft.joins.slice(0, i).map((x) => x.table)].filter(Boolean) as string[]
                    const leftOptions = before.flatMap((t) => (tables.find((x) => x.name === t)?.columns ?? []).map((c) => `${t}.${c.name}`))
                    const set = (patch: Partial<typeof j>) => setDraft({ ...draft, joins: draft.joins.map((x, k) => (k === i ? { ...x, ...patch } : x)) })
                    return (
                      <Stack key={i} direction="row" spacing={1} sx={{ mt: 1, alignItems: 'flex-start' }}>
                        <TextField select size="small" value={j.type} sx={{ width: 120 }} onChange={(e) => set({ type: e.target.value as 'INNER' | 'LEFT' })}
                          slotProps={{ htmlInput: { 'aria-label': `Join ${i + 1} type` } }}>
                          <MenuItem value="INNER">JOIN</MenuItem>
                          <MenuItem value="LEFT">LEFT JOIN</MenuItem>
                        </TextField>
                        <TextField select size="small" value={j.table} sx={{ width: 200 }} error={!!err(`${at}.table`)} helperText={err(`${at}.table`)}
                          onChange={(e) => set({ table: e.target.value, rightColumn: '' })} slotProps={{ htmlInput: { 'aria-label': `Join ${i + 1} table` } }}>
                          {tables.map((t) => <MenuItem key={t.id} value={t.name}>{t.name}</MenuItem>)}
                        </TextField>
                        <Typography sx={{ pt: 1 }}>on</Typography>
                        <TextField select size="small" value={j.leftColumn} sx={{ width: 240 }} error={!!err(`${at}.leftColumn`)} helperText={err(`${at}.leftColumn`)}
                          onChange={(e) => set({ leftColumn: e.target.value })} slotProps={{ htmlInput: { 'aria-label': `Join ${i + 1} column of the view` } }}>
                          {leftOptions.map((o) => <MenuItem key={o} value={o}>{o}</MenuItem>)}
                        </TextField>
                        <Typography sx={{ pt: 1 }}>=</Typography>
                        <TextField select size="small" value={j.rightColumn} sx={{ width: 200 }} error={!!err(`${at}.rightColumn`)} helperText={err(`${at}.rightColumn`)}
                          onChange={(e) => set({ rightColumn: e.target.value })} slotProps={{ htmlInput: { 'aria-label': `Join ${i + 1} column of the table` } }}>
                          {(tables.find((t) => t.name === j.table)?.columns ?? []).map((c) => <MenuItem key={c.name} value={c.name}>{j.table}.{c.name}</MenuItem>)}
                        </TextField>
                        <IconButton aria-label={`Remove join ${i + 1}`} onClick={() => setDraft({ ...draft, joins: draft.joins.filter((_, k) => k !== i) })}><DeleteOutlinedIcon fontSize="small" /></IconButton>
                      </Stack>
                    )
                  })}
                </Box>
                <Box>
                  <Stack direction="row" sx={{ alignItems: 'center' }}>
                    <Typography variant="subtitle2" sx={{ flex: 1 }}>Columns it shows</Typography>
                    <Button size="small" startIcon={<AddIcon />} onClick={() => setDraft({ ...draft, columns: [...draft.columns, { expression: '', alias: '' }] })}>Add a column</Button>
                    <Button size="small" disabled={!qualified.length} onClick={() => setDraft({ ...draft, columns: qualified.map((q) => ({ expression: q, alias: '' })) })}>All columns</Button>
                  </Stack>
                  {err('columns') && <Typography color="error" variant="caption">{err('columns')}</Typography>}
                  {draft.columns.map((c, i) => (
                    <Stack key={i} direction="row" spacing={1} sx={{ mt: 1 }}>
                      <Autocomplete freeSolo size="small" sx={{ flex: 1 }} options={qualified} value={c.expression}
                        onInputChange={(_, v) => setDraft({ ...draft, columns: draft.columns.map((x, k) => (k === i ? { ...x, expression: v } : x)) })}
                        renderInput={(params) => <TextField {...params} label={`Column ${i + 1}`} placeholder="table.column, or an SQL expression"
                          error={!!err(`columns[${i}].expression`)} helperText={err(`columns[${i}].expression`)} />} />
                      <TextField size="small" label="As" value={c.alias ?? ''} sx={{ width: 200 }}
                        onChange={(e) => setDraft({ ...draft, columns: draft.columns.map((x, k) => (k === i ? { ...x, alias: e.target.value } : x)) })} />
                      <IconButton aria-label={`Remove view column ${i + 1}`} onClick={() => setDraft({ ...draft, columns: draft.columns.filter((_, k) => k !== i) })}><DeleteOutlinedIcon fontSize="small" /></IconButton>
                    </Stack>
                  ))}
                </Box>
                <TextField label="Only rows where (optional)" value={draft.where ?? ''} onChange={(e) => setDraft({ ...draft, where: e.target.value })}
                  placeholder="e.g. payment.status <> 'REJECTED'" slotProps={{ htmlInput: { style: { fontFamily: 'monospace' } } }} />
              </Stack>
            </CardContent>
          </Card>
        )}
        <Typography variant="subtitle2" sx={{ mt: 2, mb: 0.5 }}>The SELECT it runs {dirty && <Typography component="span" variant="caption" color="warning.main">(as saved)</Typography>}</Typography>
        <Box component="pre" sx={{ m: 0, p: 1.5, bgcolor: 'grey.50', borderRadius: 1, fontSize: 13, overflowX: 'auto' }} aria-label="The SELECT it runs">{view.select}</Box>
      </Box>
      <ConfirmDialog open={deleting} title={`Delete the view ${view.name}?`} onClose={() => setDeleting(false)}
        onConfirm={async () => {
          setDeleting(false)
          try { await api.deleteView(projectId, view.id); await onSaved(); onDeleted() } catch (e) { setError(e) }
        }} />
    </>
  )
}
