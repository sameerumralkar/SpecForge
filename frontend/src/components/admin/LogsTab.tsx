import { useEffect, useState } from 'react'
import {
  Alert, Box, Button, Chip, FormControlLabel, IconButton, MenuItem, Stack, Switch, Table, TableBody, TableCell, TableHead,
  TableRow, TextField, Tooltip, Typography,
} from '@mui/material'
import RefreshIcon from '@mui/icons-material/Refresh'
import DownloadIcon from '@mui/icons-material/Download'
import ClearIcon from '@mui/icons-material/Clear'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { api, downloads } from '../../api/client'
import type { LogEntry } from '../../api/types'
import { ErrorSummary } from '../ErrorSummary'

const mono = { fontFamily: 'ui-monospace, SFMono-Regular, Menlo, monospace', fontSize: 12 }
const LEVEL_COLOR: Record<string, 'error' | 'warning' | 'info' | 'default'> = { ERROR: 'error', WARN: 'warning', INFO: 'info', DEBUG: 'default', TRACE: 'default' }

/**
 * The server's log, newest first: every API call (with its request id), sign-ins and administration, what each feature
 * did, and errors with their stack traces. Filter it, follow one request, download the file, or switch on detail.
 */
export function LogsTab() {
  const client = useQueryClient()
  const [level, setLevel] = useState('INFO')
  const [text, setText] = useState('')
  const [requestId, setRequestId] = useState('')
  const [follow, setFollow] = useState(false)
  const [open, setOpen] = useState<number | null>(null)
  const [error, setError] = useState<unknown>(null)
  const filter = { level, text: text.trim(), requestId: requestId.trim(), limit: 500 }
  const logs = useQuery({
    queryKey: ['admin', 'logs', filter], queryFn: () => api.logs(filter), staleTime: 0,
    refetchInterval: follow ? 5000 : false,
  })
  useEffect(() => setOpen(null), [level, text, requestId])

  const detail = (logs.data?.level ?? 'INFO') as 'INFO' | 'DEBUG' | 'TRACE'
  const switchDetail = async (wanted: 'INFO' | 'DEBUG' | 'TRACE') => {
    try {
      await api.setLogLevel(wanted)
      setError(null)
      await client.invalidateQueries({ queryKey: ['admin', 'logs'] })
    } catch (e) {
      setError(e)
    }
  }

  return (
    <Box>
      <Stack direction="row" spacing={1.5} sx={{ mb: 2, alignItems: 'center', flexWrap: 'wrap', rowGap: 1 }}>
        <TextField select size="small" label="At least" value={level} onChange={(e) => setLevel(e.target.value)} sx={{ width: 130 }}>
          {['TRACE', 'DEBUG', 'INFO', 'WARN', 'ERROR'].map((l) => <MenuItem key={l} value={l}>{l}</MenuItem>)}
        </TextField>
        <TextField size="small" label="Containing" placeholder="a user, a project, an error…" value={text} onChange={(e) => setText(e.target.value)}
          sx={{ width: 280 }} />
        <TextField size="small" label="Request" placeholder="e.g. 3f2a9c1b" value={requestId} onChange={(e) => setRequestId(e.target.value)}
          sx={{ width: 160 }} slotProps={{ input: { endAdornment: requestId ? (
            <IconButton size="small" aria-label="Clear the request" onClick={() => setRequestId('')}><ClearIcon fontSize="small" /></IconButton>) : undefined } }} />
        <Tooltip title="Refresh"><IconButton aria-label="Refresh" onClick={() => void logs.refetch()}><RefreshIcon /></IconButton></Tooltip>
        <FormControlLabel control={<Switch checked={follow} onChange={(e) => setFollow(e.target.checked)} />} label="Follow" />
        <Box sx={{ flex: 1 }} />
        <Tooltip placement="left" title={'Normal: changes, errors and slow calls. Detailed: also every read and more detail. Trace every call: also each '
          + 'call into every controller and service, with its arguments (ids and short names only) and how long it took. Back to normal at the next restart.'}>
          <TextField select size="small" label="Logging detail" value={detail} disabled={!logs.data} sx={{ width: 190 }}
            onChange={(e) => void switchDetail(e.target.value as 'INFO' | 'DEBUG' | 'TRACE')}>
            <MenuItem value="INFO">Normal</MenuItem>
            <MenuItem value="DEBUG">Detailed</MenuItem>
            <MenuItem value="TRACE">Trace every call</MenuItem>
          </TextField>
        </Tooltip>
        <Button startIcon={<DownloadIcon />} href={downloads.logFile()} disabled={!logs.data?.available}>Download log file</Button>
      </Stack>
      <ErrorSummary error={error ?? logs.error} />
      {logs.data && !logs.data.available && (
        <Alert severity="info">There is no log file{logs.data.file ? ` at ${logs.data.file} yet` : ': logging.file.name is not set'}.</Alert>
      )}
      {logs.data?.available && (
        <>
          <Typography variant="caption" color="text.secondary" component="div" sx={{ mb: 1 }}>
            {logs.data.entries.length === 0 ? 'Nothing matches.' : `The latest ${logs.data.entries.length}${logs.data.more ? ' (older ones match too)' : ''}`}
            {' '}from <code>{logs.data.file}</code>. Click a request id to follow that request; click a line to see all of it.
          </Typography>
          <Table size="small" aria-label="Log" sx={{ tableLayout: 'fixed' }}>
            <TableHead>
              <TableRow>
                <TableCell sx={{ width: 170 }}>When</TableCell>
                <TableCell sx={{ width: 80 }}>Level</TableCell>
                <TableCell sx={{ width: 110 }}>Who</TableCell>
                <TableCell sx={{ width: 100 }}>Request</TableCell>
                <TableCell>What</TableCell>
              </TableRow>
            </TableHead>
            <TableBody>
              {logs.data.entries.map((e, i) => (
                <Row key={`${e.time}-${i}`} entry={e} open={open === i} onToggle={() => setOpen(open === i ? null : i)} onRequest={setRequestId} />
              ))}
            </TableBody>
          </Table>
        </>
      )}
    </Box>
  )
}

function Row({ entry: e, open, onToggle, onRequest }: { entry: LogEntry; open: boolean; onToggle: () => void; onRequest: (id: string) => void }) {
  const firstLine = e.message.split('\n')[0]
  const longer = e.message.includes('\n') || firstLine.length > 160
  return (
    <TableRow hover onClick={onToggle} sx={{ cursor: longer ? 'pointer' : 'default', verticalAlign: 'top' }}>
      <TableCell sx={mono}>{new Date(e.time).toLocaleString()}</TableCell>
      <TableCell><Chip size="small" label={e.level} color={LEVEL_COLOR[e.level] ?? 'default'} variant={e.level === 'DEBUG' ? 'outlined' : 'filled'} /></TableCell>
      <TableCell sx={{ overflow: 'hidden', textOverflow: 'ellipsis' }}>{e.user ?? ''}</TableCell>
      <TableCell sx={mono}>
        {e.requestId && (
          <Box component="button" type="button" aria-label={`Follow request ${e.requestId}`}
            onClick={(ev: React.MouseEvent) => { ev.stopPropagation(); onRequest(e.requestId!) }}
            sx={{ ...mono, border: 0, p: 0, bgcolor: 'transparent', color: 'primary.main', cursor: 'pointer', textDecoration: 'underline' }}>
            {e.requestId}
          </Box>
        )}
      </TableCell>
      <TableCell sx={{ ...mono, whiteSpace: open ? 'pre-wrap' : 'nowrap', overflow: 'hidden', textOverflow: 'ellipsis', wordBreak: 'break-word' }}>
        <Typography component="span" variant="caption" color="text.secondary" sx={{ mr: 1 }}>{e.logger.replace(/^dev\.specbuilder\./, '')}</Typography>
        {open ? e.message : firstLine}
      </TableCell>
    </TableRow>
  )
}
