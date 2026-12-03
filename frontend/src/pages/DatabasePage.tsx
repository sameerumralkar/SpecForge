import { useEffect, useState } from 'react'
import { useNavigate, useParams } from 'react-router'
import {
  Alert, AlertTitle, Box, Button, Checkbox, CircularProgress, Dialog, DialogActions, DialogContent, DialogTitle, FormControlLabel, List,
  ListItemButton, ListItemText, MenuItem, Stack, Tab, Tabs, TextField, Typography,
} from '@mui/material'
import AddIcon from '@mui/icons-material/Add'
import FileDownloadIcon from '@mui/icons-material/FileDownload'
import Inventory2OutlinedIcon from '@mui/icons-material/Inventory2Outlined'
import { useQueryClient } from '@tanstack/react-query'
import { api, downloads } from '../api/client'
import { keys, useDatabase, usePayloads } from '../api/hooks'
import type { DbDialect } from '../api/types'
import { ErrorSummary } from '../components/ErrorSummary'
import { DiagramPanel } from '../components/DiagramPanel'
import { ScreenHelp } from '../components/help/ScreenHelp'
import { TableEditor } from '../components/database/TableEditor'
import { ViewEditor } from '../components/database/ViewEditor'
import { useEditLock } from '../lib/access'

type Tab = 'tables' | 'views' | 'diagram' | 'ddl'

/**
 * The database design: tables (columns, keys, links, indexes) and views; the database it is for; the ER diagram; and the
 * DDL for Oracle, MariaDB, PostgreSQL or MySQL. The generated code stores each object in its designed table.
 */
export function DatabasePage() {
  const { projectId, tab: tabParam, itemId } = useParams()
  const tab: Tab = (['tables', 'views', 'diagram', 'ddl'] as Tab[]).includes(tabParam as Tab) ? (tabParam as Tab) : 'tables'
  const database = useDatabase(projectId)
  const navigate = useNavigate()
  const client = useQueryClient()
  const lock = useEditLock()
  const [error, setError] = useState<unknown>(null)
  const [fromObjects, setFromObjects] = useState(false)
  const base = `/projects/${projectId}/database`

  const refresh = async () => {
    await client.invalidateQueries({ queryKey: ['projects', projectId, 'database'] })
    await client.invalidateQueries({ queryKey: keys.diagrams(projectId!) })
    await client.invalidateQueries({ queryKey: keys.project(projectId!) })
    await client.invalidateQueries({ queryKey: ['projects', projectId, 'versions'] })
  }
  const act = async (call: () => Promise<unknown>) => {
    try { await call(); setError(null); await refresh() } catch (e) { setError(e) }
  }
  const freeName = (wanted: string) => {
    const taken = new Set([...(database.data?.tables ?? []), ...(database.data?.views ?? [])].map((x) => x.name.toLowerCase()))
    let name = wanted
    for (let n = 2; taken.has(name); n++) name = `${wanted}_${n}`
    return name
  }

  if (!database.data) return database.error ? <Box sx={{ p: 3 }}><ErrorSummary error={database.error} /></Box> : <CircularProgress sx={{ m: 4 }} />
  const d = database.data
  const table = tab === 'tables' ? d.tables.find((t) => t.id === itemId) ?? d.tables[0] : undefined
  const view = tab === 'views' ? d.views.find((v) => v.id === itemId) ?? d.views[0] : undefined
  const errors = d.problems.filter((p) => p.severity === 'ERROR')

  return (
    <Box sx={{ display: 'flex', flexDirection: 'column', minHeight: '100%' }}>
      <Box sx={{ px: 3, pt: 2, borderBottom: 1, borderColor: 'divider', bgcolor: 'background.paper' }}>
        <Stack direction="row" spacing={2} sx={{ alignItems: 'center' }}>
          <Box sx={{ flex: 1 }}>
            <Stack direction="row" spacing={1} sx={{ alignItems: 'center' }}>
              <Typography variant="h5">Database</Typography>
              <ScreenHelp screen="database" />
            </Stack>
            <Typography variant="body2" color="text.secondary">
              {d.tables.length} table{d.tables.length === 1 ? '' : 's'}, {d.views.length} view{d.views.length === 1 ? '' : 's'}.
              The generated code stores each object in its table, and gets the schema as a Flyway migration.
            </Typography>
          </Box>
          <TextField select size="small" label="Database" value={d.dialect} sx={{ width: 180 }} disabled={lock.locked}
            onChange={(e) => act(() => api.setDbDialect(projectId!, e.target.value as DbDialect))}>
            {d.dialects.map((x) => <MenuItem key={x.dialect} value={x.dialect}>{x.label}</MenuItem>)}
          </TextField>
          <Button variant="outlined" startIcon={<Inventory2OutlinedIcon />} disabled={lock.locked} onClick={() => setFromObjects(true)}>Create from objects…</Button>
        </Stack>
        <Tabs value={tab} onChange={(_, v) => navigate(`${base}/${v}`)}>
          <Tab value="tables" label={`Tables (${d.tables.length})`} />
          <Tab value="views" label={`Views (${d.views.length})`} />
          <Tab value="diagram" label="ER diagram" />
          <Tab value="ddl" label="DDL" />
        </Tabs>
      </Box>
      <Box sx={{ px: 3, pt: error || d.problems.length ? 2 : 0 }}>
        <ErrorSummary error={error} />
        {d.problems.length > 0 && (
          <Alert severity={errors.length ? 'error' : 'warning'} sx={{ mb: 1 }}>
            <AlertTitle>{d.problems.length} thing{d.problems.length === 1 ? '' : 's'} to look at</AlertTitle>
            <ul style={{ margin: 0, paddingLeft: 18 }}>{d.problems.map((p, i) => <li key={i}><code>{p.where}</code>: {p.message}</li>)}</ul>
          </Alert>
        )}
      </Box>

      {(tab === 'tables' || tab === 'views') && (
        <Box sx={{ display: 'flex', flex: 1, minHeight: 0 }}>
          <Box component="nav" sx={{ width: 240, flexShrink: 0, borderRight: 1, borderColor: 'divider' }}>
            <Box sx={{ p: 1.5 }}>
              <Button size="small" startIcon={<AddIcon />} fullWidth disabled={lock.locked || (tab === 'views' && !d.tables.length)}
                onClick={() => act(async () => {
                  if (tab === 'tables') {
                    const t = await api.createTable(projectId!, { name: freeName('new_table'), columns: [{ name: 'id', type: 'UUID', primaryKey: true }], indexes: [] })
                    navigate(`${base}/tables/${t.id}`)
                  } else {
                    const from = d.tables[0]
                    const v = await api.createView(projectId!, { name: freeName(`${from.name}_view`), from: from.name, joins: [],
                      columns: from.columns.map((c) => ({ expression: `${from.name}.${c.name}` })) })
                    navigate(`${base}/views/${v.id}`)
                  }
                })}>
                {tab === 'tables' ? 'New table' : 'New view'}
              </Button>
            </Box>
            <List dense aria-label={tab === 'tables' ? 'Tables' : 'Views'}>
              {(tab === 'tables' ? d.tables : d.views).map((x) => (
                <ListItemButton key={x.id} selected={x.id === (table ?? view)?.id} onClick={() => navigate(`${base}/${tab}/${x.id}`)}>
                  <ListItemText primary={x.name} slotProps={{ primary: { sx: { fontFamily: 'monospace', fontSize: 14 } } }}
                    secondary={'columns' in x && tab === 'tables' ? `${x.columns.length} columns${(x as { object?: string | null }).object ? ` · ${(x as { object?: string | null }).object}` : ''}` : undefined} />
                </ListItemButton>
              ))}
            </List>
            {tab === 'tables' && d.tables.length === 0 && (
              <Typography variant="body2" color="text.secondary" sx={{ px: 2 }}>
                No tables yet. <strong>Create from objects</strong> drafts them from the objects your Persist rules save.
              </Typography>
            )}
          </Box>
          <Box sx={{ flex: 1, minWidth: 0 }}>
            {table && <TableEditor key={table.id} projectId={projectId!} table={table} tables={d.tables} onSaved={refresh} onDeleted={() => navigate(`${base}/tables`)} />}
            {view && <ViewEditor key={view.id} projectId={projectId!} view={view} tables={d.tables} onSaved={refresh} onDeleted={() => navigate(`${base}/views`)} />}
          </Box>
        </Box>
      )}
      {tab === 'diagram' && (
        <Box sx={{ flex: 1, display: 'flex', minHeight: 560, m: 3, border: 1, borderColor: 'divider', borderRadius: 1, overflow: 'hidden' }}>
          {d.tables.length ? <DiagramPanel projectId={projectId!} only="database" /> : <Typography color="text.secondary" sx={{ p: 3 }}>Add a table to see the diagram.</Typography>}
        </Box>
      )}
      {tab === 'ddl' && <DdlTab projectId={projectId!} dialect={d.dialect} dialects={d.dialects} />}
      {fromObjects && <FromObjectsDialog projectId={projectId!} onClose={() => setFromObjects(false)}
        onDone={async (created) => { await refresh(); setFromObjects(false); if (created) navigate(`${base}/tables`) }} />}
    </Box>
  )
}

function DdlTab({ projectId, dialect, dialects }: { projectId: string; dialect: DbDialect; dialects: { dialect: DbDialect; label: string }[] }) {
  const [chosen, setChosen] = useState<DbDialect>(dialect)
  const [sql, setSql] = useState<string | null>(null)
  const [error, setError] = useState<unknown>(null)
  useEffect(() => {
    let cancelled = false
    api.ddl(projectId, chosen).then((s) => { if (!cancelled) { setSql(s); setError(null) } }).catch((e) => !cancelled && setError(e))
    return () => { cancelled = true }
  }, [projectId, chosen])
  return (
    <Box sx={{ p: 3 }}>
      <Stack direction="row" spacing={2} sx={{ alignItems: 'center', mb: 2 }}>
        <TextField select size="small" label="DDL for" value={chosen} onChange={(e) => setChosen(e.target.value as DbDialect)} sx={{ width: 200 }}>
          {dialects.map((x) => <MenuItem key={x.dialect} value={x.dialect}>{x.label}{x.dialect === dialect ? ' (this project)' : ''}</MenuItem>)}
        </TextField>
        <Button variant="outlined" startIcon={<FileDownloadIcon />} component="a" href={downloads.ddl(projectId, chosen)} download>Download .sql</Button>
        <Button onClick={() => sql && navigator.clipboard?.writeText(sql)} disabled={!sql}>Copy</Button>
      </Stack>
      <ErrorSummary error={error} />
      <Box component="pre" aria-label="DDL" sx={{ m: 0, p: 2, bgcolor: 'grey.50', borderRadius: 1, fontSize: 13, overflow: 'auto', maxHeight: '70vh' }}>
        {sql ?? 'Loading…'}
      </Box>
    </Box>
  )
}

function FromObjectsDialog({ projectId, onClose, onDone }: { projectId: string; onClose: () => void; onDone: (created: boolean) => void }) {
  const payloads = usePayloads(projectId)
  const [chosen, setChosen] = useState<string[] | null>(null)
  const [error, setError] = useState<unknown>(null)
  const [result, setResult] = useState<{ created: string[]; skipped: string[] } | null>(null)
  useEffect(() => {
    api.persistedObjects(projectId).then((names) => setChosen((c) => c ?? names)).catch(() => setChosen((c) => c ?? []))
  }, [projectId])
  const objects = (payloads.data ?? []).filter((p) => p.role === 'OBJECT' || chosen?.includes(p.name))
  const create = async () => {
    try {
      const r = await api.tablesFromObjects(projectId, chosen ?? [])
      setResult({ created: r.created, skipped: r.skipped })
      setError(null)
    } catch (e) {
      setError(e)
    }
  }
  return (
    <Dialog open onClose={onClose} fullWidth maxWidth="sm">
      <DialogTitle>Tables from objects</DialogTitle>
      <DialogContent>
        {result ? (
          <Stack spacing={1}>
            <Alert severity="success">Made {result.created.length ? result.created.join(', ') : 'no tables'}.</Alert>
            {result.skipped.length > 0 && <Alert severity="info">Left alone: {result.skipped.join('; ')}</Alert>}
            <Typography variant="body2" color="text.secondary">Check the names, types and sizes; then the links between them on the ER diagram.</Typography>
          </Stack>
        ) : (
          <>
            <Typography variant="body2" color="text.secondary" sx={{ mb: 1 }}>
              A table per object: a column per field (its id field, e.g. qrId, as the key), a link to the table of an object it holds,
              and for a list of objects, a link from their table back to it. Ticked first: the objects your Persist rules save.
            </Typography>
            <ErrorSummary error={error} />
            {chosen === null ? <CircularProgress size={24} /> : objects.map((p) => (
              <FormControlLabel key={p.id} sx={{ display: 'flex' }} label={p.name}
                control={<Checkbox checked={chosen.includes(p.name)} onChange={(e) => setChosen(e.target.checked ? [...chosen, p.name] : chosen.filter((x) => x !== p.name))} />} />
            ))}
          </>
        )}
      </DialogContent>
      <DialogActions>
        {result ? <Button variant="contained" onClick={() => onDone(result.created.length > 0)}>Done</Button> : <>
          <Button onClick={onClose}>Cancel</Button>
          <Button variant="contained" disabled={!chosen?.length} onClick={create}>Create the tables</Button>
        </>}
      </DialogActions>
    </Dialog>
  )
}
