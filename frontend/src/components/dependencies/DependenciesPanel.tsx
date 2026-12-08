import { useState } from 'react'
import { Link as RouterLink, useNavigate } from 'react-router'
import {
  Alert, Box, Button, Checkbox, Chip, CircularProgress, FormControlLabel, Link, Paper, Stack, Table, TableBody, TableCell,
  TableHead, TableRow, Tooltip, Typography,
} from '@mui/material'
import DownloadIcon from '@mui/icons-material/Download'
import { api, downloads } from '../../api/client'
import { useDependencies } from '../../api/hooks'
import type { DependencyIssue, HttpMethod } from '../../api/types'
import { useEditLock } from '../../lib/access'
import { ErrorSummary } from '../ErrorSummary'
import { MethodChip } from '../MethodChip'
import { LibrariesDialog } from './LibrariesDialog'

const mono = { fontFamily: 'ui-monospace, SFMono-Regular, Menlo, monospace', fontSize: 13 }

/**
 * Everything an endpoint depends on, resolved: the objects of its request and responses and every object inside them,
 * the objects its steps use, the error codes it can answer with, the services its enrich steps call, and the libraries
 * its code needs. Shows what is missing, adds missing error responses, and downloads it all as a bundle.
 */
export function DependenciesPanel({ projectId, endpointId, endpointDirty, onEndpointChanged }: {
  projectId: string
  endpointId: string
  /** The endpoint has unsaved changes: changes made here would clash with them. */
  endpointDirty: boolean
  /** The endpoint was changed here (responses added): reload it. */
  onEndpointChanged: () => Promise<void>
}) {
  const deps = useDependencies(projectId, endpointId)
  const lock = useEditLock()
  const navigate = useNavigate()
  const [withCode, setWithCode] = useState(true)
  const [adding, setAdding] = useState(false)
  const [error, setError] = useState<unknown>(null)
  const [libraries, setLibraries] = useState(false)
  const base = `/projects/${projectId}`

  if (deps.error) return <ErrorSummary error={deps.error} />
  if (!deps.data) return <CircularProgress />
  const d = deps.data

  const addResponses = async () => {
    setAdding(true)
    try {
      await api.addErrorResponses(projectId, endpointId)
      setError(null)
      await onEndpointChanged()
      await deps.refetch()
    } catch (e) {
      setError(e)
    } finally {
      setAdding(false)
    }
  }

  const fixButton = (issue: DependencyIssue) => {
    if (issue.fix === 'error-responses') {
      const why = lock.locked ? lock.reason : endpointDirty ? 'Save or discard your changes to this endpoint first.' : null
      return (
        <Tooltip title={why ?? `Adds ${d.missingErrorStatuses.join(', ')}, described by the error codes`}>
          <span>
            <Button size="small" color="inherit" disabled={!!why || adding} onClick={addResponses}>
              {adding ? 'Adding…' : 'Add the responses'}
            </Button>
          </span>
        </Tooltip>
      )
    }
    if (issue.fix === 'io') return <Button size="small" color="inherit" onClick={() => navigate(`${base}/endpoints/${endpointId}/io`)}>Open request / response</Button>
    if (issue.fix === 'rules') return <Button size="small" color="inherit" onClick={() => navigate(`${base}/endpoints/${endpointId}/rules`)}>Open processing rules</Button>
    return null
  }

  return (
    <Stack spacing={3}>
      <Stack direction="row" spacing={2} sx={{ alignItems: 'center', flexWrap: 'wrap', rowGap: 1 }}>
        <Typography variant="body2" color="text.secondary" sx={{ flex: 1, minWidth: 280 }}>
          Everything <b>{d.endpointName}</b> needs, resolved through every object inside its request and responses. The bundle
          holds its spec, a self-contained JSON Schema per object, this list, and a Maven project of its code alone.
        </Typography>
        <FormControlLabel control={<Checkbox size="small" checked={withCode} onChange={(e) => setWithCode(e.target.checked)} />}
          label={<Typography variant="body2">Include code</Typography>} />
        <Tooltip title={withCode && !d.codeReady ? 'The code has errors, so the bundle leaves it out (see below)' : ''}>
          <Button variant="contained" startIcon={<DownloadIcon />} href={downloads.endpointBundle(projectId, endpointId, withCode)}>
            Download with dependencies
          </Button>
        </Tooltip>
      </Stack>

      <ErrorSummary error={error} />
      {d.issues.length > 0 && (
        <Stack spacing={1} aria-label="Things to check">
          {d.issues.map((issue, i) => (
            <Alert key={i} severity={issue.severity === 'ERROR' ? 'error' : issue.severity === 'WARNING' ? 'warning' : 'info'}
              action={fixButton(issue)}>
              {issue.message}
            </Alert>
          ))}
        </Stack>
      )}
      {d.issues.length === 0 && <Alert severity="success">Nothing is missing: every object, error code and service is in place.</Alert>}

      <Section title="Objects" count={d.objects.length} empty="The endpoint uses no objects.">
        <TableHead>
          <TableRow><TableCell>Object</TableCell><TableCell>Kind</TableCell><TableCell align="right">Fields</TableCell><TableCell>Needed as</TableCell></TableRow>
        </TableHead>
        <TableBody>
          {d.objects.map((o) => (
            <TableRow key={o.id}>
              <TableCell>
                <Link component={RouterLink} to={`${base}/payloads/${o.id}`}>{o.name}</Link>
                {o.fromLibrary && <Chip size="small" label="library" variant="outlined" sx={{ ml: 1 }} />}
              </TableCell>
              <TableCell>{o.role ? o.role.toLowerCase() : ''}</TableCell>
              <TableCell align="right">{o.fieldCount}</TableCell>
              <TableCell>
                <Stack direction="row" sx={{ flexWrap: 'wrap', gap: 0.5 }}>
                  {o.usedAs.map((u) => <Chip key={u} size="small" label={u} />)}
                </Stack>
              </TableCell>
            </TableRow>
          ))}
        </TableBody>
      </Section>

      <Section title="Error codes" count={d.errorCodes.length} empty="No error codes are linked to these objects or steps.">
        <TableHead>
          <TableRow><TableCell>Code</TableCell><TableCell>Status</TableCell><TableCell>Message</TableCell><TableCell>From</TableCell></TableRow>
        </TableHead>
        <TableBody>
          {d.errorCodes.map((c) => (
            <TableRow key={c.id}>
              <TableCell sx={mono}><Link component={RouterLink} to={`${base}/errors`}>{c.code}</Link></TableCell>
              <TableCell>{c.status}</TableCell>
              <TableCell>{c.message}</TableCell>
              <TableCell>{c.usedAs.join('; ')}</TableCell>
            </TableRow>
          ))}
        </TableBody>
      </Section>

      <Section title="Services it calls" count={d.services.length}
        empty="No enrich steps: the endpoint calls no other service. Add an enrich step to fill the response from another API.">
        <TableHead>
          <TableRow>
            <TableCell>Step</TableCell><TableCell>Service</TableCell><TableCell>Call</TableCell><TableCell>API</TableCell>
            <TableCell>Sends</TableCell><TableCell>Answers</TableCell><TableCell>Stored in</TableCell>
          </TableRow>
        </TableHead>
        <TableBody>
          {d.services.map((s) => (
            <TableRow key={s.step}>
              <TableCell>{s.step}</TableCell>
              <TableCell>
                {s.serviceName}
                {s.clientClass && <Typography variant="caption" component="div" color="text.secondary" sx={mono}>{s.clientClass}</Typography>}
              </TableCell>
              <TableCell sx={{ whiteSpace: 'nowrap' }}>
                <MethodChip endpoint={{ kind: 'REST', httpMethod: s.httpMethod as HttpMethod, operation: null }} /> <Box component="span" sx={mono}>{s.url ?? '—'}</Box>
              </TableCell>
              <TableCell>
                {s.endpointName
                  ? <Link component={RouterLink} to={`${base}/endpoints/${s.endpointId}/dependencies`}>{s.endpointName}</Link>
                  : <Typography variant="body2" color="text.secondary">{s.endpointId ? 'deleted' : 'not linked'}</Typography>}
              </TableCell>
              <TableCell>{s.requestObject ?? (['POST', 'PUT', 'PATCH'].includes(s.httpMethod) ? 'the current object' : '')}</TableCell>
              <TableCell>{s.responseObject ?? 'plain text'}</TableCell>
              <TableCell sx={mono}>{s.targetField ?? ''}</TableCell>
            </TableRow>
          ))}
        </TableBody>
      </Section>

      <Section title="Libraries of its code" count={d.libraries.length}
        action={<Button size="small" onClick={() => setLibraries(true)}>Change libraries…</Button>}>
        <TableBody>
          {d.libraries.map((l) => (
            <TableRow key={l.coordinates}>
              <TableCell sx={mono}>{l.coordinates}</TableCell>
              <TableCell>{l.reason}</TableCell>
            </TableRow>
          ))}
        </TableBody>
      </Section>
      <LibrariesDialog projectId={projectId} open={libraries} onClose={() => { setLibraries(false); void deps.refetch() }} />
    </Stack>
  )
}

function Section({ title, count, empty, action, children }: {
  title: string
  count: number
  empty?: string
  action?: React.ReactNode
  children: React.ReactNode
}) {
  return (
    <Box component="section" aria-label={title}>
      <Stack direction="row" spacing={1} sx={{ alignItems: 'center', mb: 1 }}>
        <Typography variant="subtitle1" component="h2" sx={{ fontWeight: 600 }}>{title}</Typography>
        <Chip size="small" label={count} />
        <Box sx={{ flex: 1 }} />
        {action}
      </Stack>
      {count === 0 && empty
        ? <Typography variant="body2" color="text.secondary">{empty}</Typography>
        : <Paper variant="outlined"><Table size="small">{children}</Table></Paper>}
    </Box>
  )
}
