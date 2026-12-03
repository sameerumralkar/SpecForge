import { useEffect, useState } from 'react'
import { Outlet, useLocation, useMatch, useParams } from 'react-router'
import { Box } from '@mui/material'
import { Sidebar } from '../components/Sidebar'
import { SpecPanel } from '../components/SpecPanel'
import { ResizeHandle } from '../components/ResizeHandle'
import { useEndpoints, useProject } from '../api/hooks'
import { usePreview } from '../lib/preview'
import { rememberProject } from '../lib/lastProject'
import { EditLockContext, useProjectLock } from '../lib/access'
import { ChangeBanner } from '../components/changes/ChangeBanner'

export function ProjectLayout() {
  const { projectId } = useParams()
  const preview = usePreview()
  const endpointMatch = useMatch('/projects/:projectId/endpoints/:endpointId/*')
  const endpoints = useEndpoints(projectId!)
  const project = useProject(projectId!)
  const lock = useProjectLock(project.data)
  const { pathname } = useLocation()
  useEffect(() => { if (projectId) rememberProject(projectId) }, [projectId])
  const onOutputPage = /^\/projects\/[^/]+\/(spec|code|diagrams|inventory|fields|errors|endpoints|flows(\/[^/]+)?|database(\/[^/]+){0,2}|capabilities(\/imports\/[^/]+)?)\/?$/.test(pathname)
  const focused = endpoints.data?.find((e) => e.id === endpointMatch?.params.endpointId)
  const [width, setWidth] = useState(() => Number(localStorage.getItem('preview-width')) || 520)
  const resize = (w: number) => {
    setWidth(w)
    localStorage.setItem('preview-width', String(w))
  }
  return (
    <EditLockContext.Provider value={lock}>
      <Sidebar projectId={projectId!} />
      <Box component="main" sx={{ flex: 1, minWidth: 0, overflow: 'auto', containerType: 'inline-size' }}>
        {project.data && <ChangeBanner project={project.data} />}
        <Outlet />
      </Box>
      {preview.open && !onOutputPage && !project.data?.library && (
        <>
          <ResizeHandle onResize={resize} min={360} max={1000} />
          <Box component="aside" sx={{ width, flexShrink: 0 }}>
            <SpecPanel projectId={projectId!} focus={focused && { name: focused.name, kind: focused.kind }} onClose={() => preview.setOpen(false)} />
          </Box>
        </>
      )}
    </EditLockContext.Provider>
  )
}
