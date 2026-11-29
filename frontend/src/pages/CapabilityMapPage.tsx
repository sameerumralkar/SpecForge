import { useNavigate, useParams, useSearchParams } from 'react-router'
import { Alert, Box, CircularProgress, MenuItem, Stack, Tab, Tabs, TextField, Typography } from '@mui/material'
import { ScreenHelp } from '../components/help/ScreenHelp'
import { ErrorSummary } from '../components/ErrorSummary'
import { CapabilityRadial } from '../components/map/CapabilityRadial'
import { CapabilityExplorer } from '../components/map/CapabilityExplorer'
import { useCapabilityMap, useProjects, useReport } from '../api/hooks'

export const MAP_VIEWS = [
  { id: 'radial', label: 'Capability map', description: 'Top down: an L1 capability at the centre of a radial, with what is linked to it around it. Click through the levels to L8, then to endpoints, their objects and processing rules, and the objects\' fields.' },
  { id: 'where-used', label: 'Where used', description: 'Bottom up: from a field to the objects it is in, the endpoints that use them, and the capabilities above them, up to L1.' },
] as const

/**
 * The capability map of one project, both ways: a radial view from an L1 capability down to fields, and a
 * "where used" view from a field up to L1. {@code ?project=} picks the project; without it, the first project
 * that has capabilities is shown.
 */
export function CapabilityMapPage() {
  const { view } = useParams()
  const [params, setParams] = useSearchParams()
  const navigate = useNavigate()
  const projects = useProjects()
  const current = MAP_VIEWS.find((v) => v.id === view) ?? MAP_VIEWS[0]
  const chosenId = params.get('project') ?? undefined

  // Without a chosen project, the first one that has capabilities (else the first one).
  const summary = useReport('projects', undefined, !chosenId)
  const fallback = summary.data?.projects.find((p) => p.capabilities > 0) ?? summary.data?.projects[0]
  const projectId = chosenId ?? fallback?.id
  const map = useCapabilityMap(projectId)

  return (
    <Box sx={{ flex: 1, overflow: 'auto', bgcolor: 'background.default' }}>
      <Box sx={{ p: 3, maxWidth: 1600, mx: 'auto' }}>
        <Stack direction="row" spacing={2} sx={{ alignItems: 'center', mb: 1 }}>
          <Box sx={{ flex: 1, minWidth: 0 }}>
            <Stack direction="row" spacing={1} sx={{ alignItems: 'center' }}>
              <Typography variant="h5">Capability map</Typography>
              <ScreenHelp screen="capability-map" />
            </Stack>
            <Typography variant="body2" color="text.secondary">{current.description}</Typography>
          </Box>
          <TextField select size="small" fullWidth={false} label="Project on the map" value={projectId ?? ''}
            onChange={(e) => setParams({ project: e.target.value }, { replace: true })}
            sx={{ width: 300, flexShrink: 0 }} slotProps={{ select: { displayEmpty: true }, inputLabel: { shrink: true } }}>
            {!projectId && <MenuItem value="" disabled>Choose a project</MenuItem>}
            {projects.data?.map((p) => <MenuItem key={p.id} value={p.id}>{p.name}</MenuItem>)}
          </TextField>
        </Stack>
        <Tabs value={current.id} onChange={(_, id) => navigate({ pathname: `/capability-map/${id}`, search: params.toString() })}
          sx={{ mb: 2, borderBottom: 1, borderColor: 'divider' }} aria-label="Map views">
          {MAP_VIEWS.map((v) => <Tab key={v.id} value={v.id} label={v.label} />)}
        </Tabs>
        {(() => {
          // Data first: a failed background refresh keeps showing what was loaded.
          if (!map.data) {
            const error = map.error ?? (chosenId ? null : summary.error)
            if (error) return <ErrorSummary error={error} />
            if (summary.data && !projectId) return <Typography color="text.secondary">No projects yet.</Typography>
            return <CircularProgress />
          }
          return (
            <>
              {!chosenId && map.data.capabilities.length === 0 && (
                <Alert severity="info" sx={{ mb: 2 }}>No project has capabilities yet: build the map on a project's <b>Capabilities</b> page.</Alert>
              )}
              <Typography variant="body2" color="text.secondary" sx={{ mb: 1.5 }}>
                {current.id === 'radial'
                  ? 'Choose an L1 capability on the left. Click any item around the centre to make it the centre: L2 capabilities down to L8, then endpoints, their objects and processing rules, and the objects\' fields. Back steps out one level; Back to L1 returns to the start.'
                  : 'Click a field to see the objects it is used in, an object to see the endpoints that use it (directly, or through the objects that hold it), an endpoint to see its capabilities, and a capability to go up a level, to L1.'}
              </Typography>
              {current.id === 'radial' ? <CapabilityRadial map={map.data} /> : <CapabilityExplorer map={map.data} direction="up" />}
            </>
          )
        })()}
      </Box>
    </Box>
  )
}
