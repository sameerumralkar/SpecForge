import { useVersions } from '../api/hooks'
import { useState } from 'react'
import { Link as RouterLink, useNavigate, useParams } from 'react-router'
import { Box, Button, CircularProgress, Link, Stack, ToggleButton, ToggleButtonGroup, Typography } from '@mui/material'
import AddIcon from '@mui/icons-material/Add'
import { useQueryClient } from '@tanstack/react-query'
import { ScreenHelp } from '../components/help/ScreenHelp'
import { ErrorSummary } from '../components/ErrorSummary'
import { MethodChip } from '../components/MethodChip'
import { NewEndpointDialog } from '../components/NewEndpointDialog'
import { ReportTable, type Column } from '../components/reports/ReportTable'
import { useRefreshProject, useReport } from '../api/hooks'
import type { EndpointReportRow } from '../api/types'
import { mono } from '../theme'

const few = (items: string[], none: string) => (items.length === 0
  ? <Typography variant="body2" color="text.secondary">{none}</Typography>
  : <span>{items.slice(0, 3).join(', ')}{items.length > 3 ? ` +${items.length - 3}` : ''}</span>)

/**
 * All the project's endpoints on one page: REST routes and async channels with their bodies, responses,
 * processing rules and capabilities. Sort, filter, download as CSV, open one, or create one.
 */
export function EndpointsPage() {
  const { projectId } = useParams()
  const navigate = useNavigate()
  const client = useQueryClient()
  const refresh = useRefreshProject()
  const report = useReport('endpoints', projectId)
  const [kind, setKind] = useState<'ALL' | 'REST' | 'ASYNC'>('ALL')
  const [creating, setCreating] = useState(false)
  const versions = useVersions(projectId)
  const versionOf = (name: string) => versions.data?.items.find((v) => v.kind === 'ENDPOINT' && v.key === name && !v.removed)?.version
  const columns: Column<EndpointReportRow>[] = [
    { id: 'name', label: 'Endpoint', value: (r) => r.name, render: (r) => (
      <>
        <Link component={RouterLink} to={`/projects/${projectId}/endpoints/${r.id}`} sx={{ fontFamily: mono.fontFamily, fontWeight: 600 }}>{r.name}</Link>
        {r.summary && <Typography variant="caption" color="text.secondary" sx={{ display: 'block' }}>{r.summary}</Typography>}
      </>
    ) },
    { id: 'route', label: 'Method and path / channel', value: (r) => (r.kind === 'REST' ? `${r.method ?? ''} ${r.path ?? ''}` : `${r.operation ?? ''} ${r.channel ?? ''}`),
      render: (r) => (
        <Stack direction="row" spacing={1} sx={{ alignItems: 'center' }}>
          <MethodChip endpoint={{ kind: r.kind, httpMethod: (r.method ?? undefined) as never, operation: (r.operation ?? undefined) as never }} />
          <Box component="span" sx={{ fontFamily: mono.fontFamily, fontSize: 13 }}>{r.kind === 'REST' ? r.path : `${r.channel} (${r.protocol})`}</Box>
        </Stack>
      ) },
    { id: 'version', label: 'Version', numeric: true, value: (r) => versionOf(r.name) ?? 0, render: (r) => (versionOf(r.name) ? `v${versionOf(r.name)}` : '—') },
    { id: 'application', label: 'Application', value: (r) => r.application ?? '' },
    { id: 'repository', label: 'Repository', value: (r) => r.repository ?? '' },
    { id: 'tags', label: 'Tags', value: (r) => r.tags, render: (r) => few(r.tags, '—') },
    { id: 'request', label: 'Request / message', value: (r) => (r.kind === 'REST' ? r.requestPayload : r.messagePayload) },
    { id: 'responses', label: 'Responses', value: (r) => r.responses, render: (r) => few(r.responses, '—') },
    { id: 'rules', label: 'Rules', numeric: true, value: (r) => r.rules },
    { id: 'style', label: 'Style', value: (r) => (r.implementationStyle === 'PROCESSING_ROUTE' ? 'Route' : 'Class') },
    { id: 'capabilities', label: 'Capabilities', value: (r) => r.capabilities, render: (r) => few(r.capabilities, 'not mapped') },
  ]

  if (report.error && !report.data) return <Box sx={{ p: 3 }}><ErrorSummary error={report.error} /></Box>
  if (!report.data) return <CircularProgress sx={{ m: 4 }} />
  const all = report.data.endpoints
  const rows = kind === 'ALL' ? all : all.filter((e) => e.kind === kind)
  const rest = all.filter((e) => e.kind === 'REST').length

  return (
    <Box sx={{ p: 3, maxWidth: 1400 }}>
      <Stack direction="row" spacing={2} sx={{ alignItems: 'center', mb: 2 }}>
        <Box sx={{ flex: 1, minWidth: 0 }}>
          <Stack direction="row" spacing={1} sx={{ alignItems: 'center' }}>
            <Typography variant="h5">Endpoints</Typography>
            <ScreenHelp screen="endpoints" />
          </Stack>
          <Typography variant="body2" color="text.secondary">
            {all.length} endpoint{all.length === 1 ? '' : 's'}: {rest} REST, {all.length - rest} async. Open one to edit its definition,
            request and response, processing rules and implementation.
          </Typography>
        </Box>
        <Button variant="contained" startIcon={<AddIcon />} onClick={() => setCreating(true)} sx={{ flexShrink: 0, whiteSpace: 'nowrap' }}>New endpoint</Button>
      </Stack>
      <ReportTable title="All endpoints" columns={columns} rows={rows} rowKey={(r) => r.id} fileName="endpoints"
        empty="No endpoints yet: choose New endpoint."
        toolbar={(
          <ToggleButtonGroup size="small" exclusive value={kind} onChange={(_, v) => v && setKind(v)} aria-label="Endpoint kind">
            <ToggleButton value="ALL">All</ToggleButton>
            <ToggleButton value="REST">REST</ToggleButton>
            <ToggleButton value="ASYNC">Async</ToggleButton>
          </ToggleButtonGroup>
        )} />
      <NewEndpointDialog projectId={projectId!} open={creating} onClose={() => setCreating(false)} onCreated={async (e) => {
        setCreating(false)
        await refresh(projectId!)
        await client.invalidateQueries({ queryKey: ['reports'] })
        navigate(`/projects/${projectId}/endpoints/${e.id}`)
      }} />
    </Box>
  )
}
