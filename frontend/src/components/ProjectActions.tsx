import { useState } from 'react'
import { Alert, Button, ListItemText, Menu, MenuItem, Snackbar, Stack, ToggleButton, Tooltip } from '@mui/material'
import ArrowDropDownIcon from '@mui/icons-material/ArrowDropDown'
import BoltIcon from '@mui/icons-material/Bolt'
import VerticalSplitIcon from '@mui/icons-material/VerticalSplit'
import { useQueryClient } from '@tanstack/react-query'
import { downloads } from '../api/client'
import { keys, useCode, useProject } from '../api/hooks'
import { buildDiagramsZip } from '../lib/diagramExport'
import { saveBlob } from '../lib/diagrams'
import { usePreview } from '../lib/preview'

/** A project's own actions, at the top of its menu: show the preview, and generate its spec, code or diagrams. */
export function ProjectActions({ projectId }: { projectId: string }) {
  const client = useQueryClient()
  const preview = usePreview()
  const project = useProject(projectId)
  const [menu, setMenu] = useState<HTMLElement | null>(null)
  const code = useCode(projectId, !!menu)
  const [exporting, setExporting] = useState<string | null>(null)
  const [exportError, setExportError] = useState<string | null>(null)
  const codeErrors = code.data?.problems.filter((p) => p.severity === 'ERROR').length ?? 0

  const exportDiagrams = async () => {
    setMenu(null)
    setExporting('Drawing diagrams…')
    try {
      const blob = await buildDiagramsZip(projectId, (done, total) => setExporting(`Drawing Mermaid diagrams: ${done} of ${total}`))
      const name = project.data?.name ?? 'project'
      saveBlob(blob, `${name.toLowerCase().replace(/[^a-z0-9]+/g, '-').replace(/^-|-$/g, '')}-diagrams.zip`)
    } catch (e) {
      setExportError(e instanceof Error ? e.message : String(e))
    } finally {
      setExporting(null)
    }
  }

  return (
    <Stack direction="row" spacing={1} sx={{ mt: 1 }}>
      <Tooltip title="Show the API spec, code and diagrams beside the page as you work">
        <ToggleButton value="preview" selected={preview.open} onChange={() => preview.setOpen(!preview.open)} size="small"
          sx={{ textTransform: 'none', py: 0.25 }}>
          <VerticalSplitIcon fontSize="small" sx={{ mr: 0.75 }} />Preview
        </ToggleButton>
      </Tooltip>
      <Button variant="contained" color="secondary" size="small" startIcon={<BoltIcon />} endIcon={<ArrowDropDownIcon />}
        onClick={(e) => setMenu(e.currentTarget)}>
        Generate
      </Button>
      <Menu anchorEl={menu} open={!!menu} onClose={() => setMenu(null)}>
        <MenuItem component="a" href={downloads.specsZip(projectId)} download onClick={() => {
          setMenu(null)
          setTimeout(() => client.invalidateQueries({ queryKey: keys.snapshots(projectId, 'SPECS') }), 1500)
        }}>
          <ListItemText primary="Spec" secondary="OpenAPI + AsyncAPI, YAML and JSON (.zip)" />
        </MenuItem>
        <MenuItem component="a" href={code.data?.ready ? downloads.codeZip(projectId) : undefined} download disabled={!code.data?.ready} onClick={() => {
          setMenu(null)
          setTimeout(() => client.invalidateQueries({ queryKey: keys.snapshots(projectId, 'CODE') }), 1500)
        }}>
          <ListItemText primary="Code" secondary={!code.data ? 'Checking…' : code.data.ready
            ? 'Maven project: Spring Boot + Camel (.zip)'
            : `Fix ${codeErrors} problem${codeErrors === 1 ? '' : 's'} first (see Preview → Code)`} />
        </MenuItem>
        <MenuItem onClick={exportDiagrams} disabled={!!exporting}>
          <ListItemText primary="Diagrams" secondary="Mermaid and PlantUML: sources, SVG and PNG (.zip)" />
        </MenuItem>
        <MenuItem disabled><ListItemText primary="All" secondary="Everything in one zip (Phase 6)" /></MenuItem>
      </Menu>
      <Snackbar open={!!exporting} message={exporting} anchorOrigin={{ vertical: 'bottom', horizontal: 'center' }} />
      <Snackbar open={!!exportError} autoHideDuration={8000} onClose={() => setExportError(null)}>
        <Alert severity="error" onClose={() => setExportError(null)}>{exportError}</Alert>
      </Snackbar>
    </Stack>
  )
}
