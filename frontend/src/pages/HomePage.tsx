import { useState, type ReactNode } from 'react'
import { useNavigate } from 'react-router'
import {
  Box, Button, Card, CardActionArea, CircularProgress, MenuItem, Skeleton, Stack, TextField, Typography,
} from '@mui/material'
import ApiIcon from '@mui/icons-material/ApiOutlined'
import ArrowForwardIcon from '@mui/icons-material/ArrowForward'
import HubOutlinedIcon from '@mui/icons-material/HubOutlined'
import Inventory2OutlinedIcon from '@mui/icons-material/Inventory2Outlined'
import ShortTextIcon from '@mui/icons-material/ShortText'
import { ScreenHelp } from '../components/help/ScreenHelp'
import { useQueryClient } from '@tanstack/react-query'
import { api } from '../api/client'
import { keys, useProjects, useReport } from '../api/hooks'
import type { ProjectReportRow } from '../api/types'
import { ProjectDialog } from '../components/ProjectDialog'
import { ImportDialog } from '../components/ImportDialog'
import { ErrorSummary } from '../components/ErrorSummary'
import { lastProject, rememberProject } from '../lib/lastProject'
import { onPage } from '../theme'

const plural = (n: number, one: string, many = `${one}s`) => `${n} ${n === 1 ? one : many}`

/** The four quick-access cards: where each opens, and what it counts. */
export const QUICK_ACCESS: {
  id: string
  title: string
  path: string
  colour: string
  icon: ReactNode
  description: string
  count: (r: ProjectReportRow) => string
  detail: (r: ProjectReportRow) => string
}[] = [
  {
    id: 'capabilities', title: 'Capabilities', path: 'capabilities', colour: '#4338ca', icon: <HubOutlinedIcon />,
    description: 'Your functional capability model, L1 to L8, and the APIs linked to each capability.',
    count: (r) => plural(r.capabilities, 'capability', 'capabilities'),
    detail: (r) => `${r.mappedEndpoints} of ${plural(r.endpoints, 'API')} mapped`,
  },
  {
    id: 'endpoints', title: 'Endpoints', path: 'endpoints', colour: '#059669', icon: <ApiIcon />,
    description: 'Every REST and async endpoint: routes, bodies, responses and processing rules.',
    count: (r) => plural(r.endpoints, 'endpoint'),
    detail: (r) => `${r.restEndpoints} REST · ${r.asyncEndpoints} async · ${plural(r.rules, 'rule')}`,
  },
  {
    id: 'objects', title: 'Object inventory', path: 'inventory', colour: '#9333ea', icon: <Inventory2OutlinedIcon />,
    description: 'Reusable objects such as Money or Address, to drag into requests, responses and messages.',
    count: (r) => plural(r.objects, 'object'),
    detail: (r) => `${plural(r.structures, 'structure')} built from them`,
  },
  {
    id: 'fields', title: 'Field inventory', path: 'fields', colour: '#db2777', icon: <ShortTextIcon />,
    description: 'Ready-made fields with their checks and error codes, to copy into objects.',
    count: (r) => plural(r.fieldDefinitions, 'field'),
    detail: (r) => `${plural(r.fields, 'field')} across all payloads`,
  },
]

/**
 * The landing page: a project, and quick-access cards that open its Capabilities, Endpoints, Object inventory
 * and Field inventory. It opens on the project you last had open. With no projects yet, it offers to start one.
 */
export function HomePage() {
  const projects = useProjects()
  const navigate = useNavigate()
  const client = useQueryClient()
  const [creating, setCreating] = useState(false)
  const [importing, setImporting] = useState(false)
  const [chosen, setChosen] = useState<string | null>(lastProject)

  const list = projects.data ?? []
  const project = list.find((p) => p.id === chosen) ?? list[0]
  const report = useReport('projects', project?.id, !!project)
  const row = report.data?.projects[0]

  if (projects.isPending) return <CircularProgress sx={{ m: 4 }} />
  if (projects.error) {
    return (
      <Box sx={{ p: 4 }}>
        <ErrorSummary error={projects.error} />
        <Typography>Is the backend running? Start it with <code>mvn spring-boot:run</code> in <code>backend/</code>.</Typography>
      </Box>
    )
  }

  const addSample = async () => {
    const p = await api.createSampleProject()
    await client.invalidateQueries({ queryKey: keys.projects })
    navigate(`/projects/${p.id}`)
  }
  const dialogs = (
    <>
      <ImportDialog open={importing} onClose={() => setImporting(false)} onImported={(id) => navigate(`/projects/${id}`)} />
      <ProjectDialog open={creating} onClose={() => setCreating(false)} onCreated={(p) => navigate(`/projects/${p.id}`)} />
    </>
  )

  if (!project) {
    return (
      <Box sx={{ m: 'auto', textAlign: 'center' }}>
        <Stack direction="row" spacing={1} sx={{ justifyContent: 'center', alignItems: 'center', mb: 1 }}>
          <Typography variant="h5">No projects yet</Typography>
          <ScreenHelp screen="home" />
        </Stack>
        <Typography color="text.secondary" sx={{ mb: 3 }}>
          Start from the Order Service sample, or from an empty project.
        </Typography>
        <Stack direction="row" spacing={2} sx={{ justifyContent: 'center' }}>
          <Button variant="contained" onClick={addSample}>Add the sample</Button>
          <Button variant="outlined" onClick={() => setCreating(true)}>Empty project</Button>
          <Button variant="outlined" onClick={() => setImporting(true)}>Import from files</Button>
        </Stack>
        {dialogs}
      </Box>
    )
  }

  const open = (path: string) => {
    rememberProject(project.id)
    navigate(`/projects/${project.id}/${path}`)
  }

  return (
    <Box sx={{ flex: 1, overflow: 'auto', bgcolor: 'background.default' }}>
      <Box sx={{
        px: 4, pt: 5, pb: 7, color: '#fff',
        background: 'radial-gradient(circle at 15% 20%, rgba(212,167,44,0.28) 0%, transparent 45%), radial-gradient(circle at 85% 10%, rgba(74,222,128,0.18) 0%, transparent 40%), linear-gradient(135deg, #10241a 0%, #14532d 60%, #1f6f4a 100%)',
      }}>
        <Box sx={{ maxWidth: 1200, mx: 'auto' }}>
          <Stack direction={{ xs: 'column', md: 'row' }} spacing={3} sx={{ alignItems: { md: 'flex-end' } }}>
            <Box sx={{ flex: 1 }}>
              <Stack direction="row" spacing={1} sx={{ alignItems: 'center' }}>
                <Typography variant="h4" sx={{ fontWeight: 700 }}>Welcome to SpecForge</Typography>
                <Box sx={{ '& .MuiIconButton-root': { color: '#fff' } }}><ScreenHelp screen="home" /></Box>
              </Stack>
              <Typography sx={{ opacity: 0.85, mt: 0.5, maxWidth: 640 }}>
                Design APIs once, and get specs, code and diagrams from them. Jump straight to the part of your project you want to work on.
              </Typography>
            </Box>
            <TextField select size="small" fullWidth={false} label="Project" value={project.id}
              onChange={(e) => { setChosen(e.target.value); rememberProject(e.target.value) }}
              sx={{
                width: 320, flexShrink: 0, bgcolor: 'background.paper', borderRadius: 1,
                '& .MuiInputLabel-root': { color: 'text.secondary', bgcolor: 'background.paper', px: 0.5, borderRadius: 0.5 },
              }}>
              {list.map((p) => <MenuItem key={p.id} value={p.id}>{p.name}</MenuItem>)}
            </TextField>
          </Stack>
        </Box>
      </Box>

      <Box sx={{ maxWidth: 1200, mx: 'auto', px: 4, mt: -4, pb: 5 }}>
        <Box role="list" aria-label="Quick access" sx={{ display: 'grid', gap: 2.5, gridTemplateColumns: { xs: '1fr', sm: '1fr 1fr', lg: 'repeat(4, 1fr)' } }}>
          {QUICK_ACCESS.map((q) => (
            <Card key={q.id} role="listitem" elevation={0} sx={{
              border: 1, borderColor: 'divider', borderRadius: 3, overflow: 'hidden', position: 'relative',
              transition: 'transform 160ms ease, box-shadow 160ms ease',
              '&:hover': { transform: 'translateY(-4px)', boxShadow: `0 12px 28px -12px ${q.colour}88` },
              '&::before': { content: '""', position: 'absolute', inset: '0 0 auto 0', height: 4, bgcolor: q.colour },
            }}>
              <CardActionArea onClick={() => open(q.path)} aria-label={`Open ${q.title}`} sx={{ p: 2.5, height: '100%', alignItems: 'flex-start', display: 'flex', flexDirection: 'column' }}>
                <Stack direction="row" sx={{ alignItems: 'center', width: '100%', mb: 2 }}>
                  <Box sx={{
                    width: 48, height: 48, borderRadius: 2.5, display: 'grid', placeItems: 'center', color: '#fff',
                    background: `linear-gradient(135deg, ${q.colour}bb, ${q.colour})`, boxShadow: `0 6px 14px -6px ${q.colour}`,
                    '& svg': { fontSize: 26 },
                  }}>{q.icon}</Box>
                  <Box sx={{ flex: 1 }} />
                  <ArrowForwardIcon sx={{ color: (t) => onPage(t, q.colour), opacity: 0.7 }} />
                </Stack>
                <Typography variant="h6" sx={{ fontWeight: 650 }}>{q.title}</Typography>
                {row ? (
                  <>
                    <Typography sx={{ fontSize: 22, fontWeight: 700, color: (t) => onPage(t, q.colour), mt: 0.5 }}>{q.count(row)}</Typography>
                    <Typography variant="body2" color="text.secondary">{q.detail(row)}</Typography>
                  </>
                ) : (
                  <>
                    <Skeleton width="60%" height={34} />
                    <Skeleton width="80%" />
                  </>
                )}
                <Typography variant="body2" sx={{ mt: 1.5, color: 'text.secondary', flex: 1 }}>{q.description}</Typography>
              </CardActionArea>
            </Card>
          ))}
        </Box>
        <Typography variant="body2" color="text.secondary" sx={{ mt: 3, textAlign: 'center' }}>
          Everything else (error codes, the API spec, generated code and diagrams) is in the project's left menu.{' '}
          <Button size="small" onClick={() => open('')}>Open {project.name}</Button>
        </Typography>
      </Box>
      {dialogs}
    </Box>
  )
}
