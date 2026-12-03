import { LibraryOverview } from '../components/library/LibraryOverview'
import { useState } from 'react'
import { useNavigate, useParams } from 'react-router'
import { Alert, Box, Button, Card, CardContent, CircularProgress, MenuItem, Stack, TextField, Typography } from '@mui/material'
import { useQueryClient } from '@tanstack/react-query'
import { api, downloads } from '../api/client'
import FileDownloadIcon from '@mui/icons-material/FileDownload'
import { keys, useProject } from '../api/hooks'
import type { DtoStyle, Project, ProjectRequest } from '../api/types'
import { EditorHeader } from '../components/EditorHeader'
import { ErrorSummary } from '../components/ErrorSummary'
import { errorText } from '../lib/errors'
import { ConfirmDialog } from '../components/ConfirmDialog'
import { ProjectForm } from '../editors/ProjectForm'
import { useDraft } from '../lib/useDraft'
import { UnsavedChangesGuard } from '../components/UnsavedChangesGuard'
import { useAccess } from '../lib/access'
import { StartChangeDialog } from '../components/changes/StartChangeDialog'

const toRequest = (p: Project): ProjectRequest => ({
  name: p.name, basePackage: p.basePackage, version: p.version, description: p.description ?? '',
  defaultImplementationStyle: p.defaultImplementationStyle, allowCircularReferences: p.allowCircularReferences,
  dtoSuffix: p.dtoSuffix ?? '', dtoPackage: p.dtoPackage ?? 'dto', dtoStyle: p.dtoStyle ?? 'CLASS',
})

export function ProjectPage() {
  const { projectId } = useParams()
  const project = useProject(projectId!)
  if (!project.data) return project.error ? <Box sx={{ p: 3 }}><ErrorSummary error={project.error} /></Box> : <CircularProgress sx={{ m: 4 }} />
  if (project.data.library) return <LibraryOverview />
  return <ProjectSettings key={project.data.id} project={project.data} />
}

function ProjectSettings({ project }: { project: Project }) {
  const navigate = useNavigate()
  const client = useQueryClient()
  const { draft, setDraft, dirty, saved, reset } = useDraft(toRequest(project))
  const [error, setError] = useState<unknown>(null)
  const [confirmDelete, setConfirmDelete] = useState(false)
  const [askDelete, setAskDelete] = useState(false)
  const access = useAccess()
  // Under approval, a live project is deleted by an approved change; a working copy goes by cancelling its change.
  const deleteNeedsApproval = access.needsApproval && !project.draft

  const save = async () => {
    try {
      const updated = await api.updateProject(project.id, draft)
      saved(toRequest(updated))
      setError(null)
      await client.invalidateQueries({ queryKey: keys.projects })
    } catch (e) {
      setError(e)
    }
  }

  const remove = async () => {
    await api.deleteProject(project.id)
    client.removeQueries({ queryKey: keys.project(project.id) })
    await client.invalidateQueries({ queryKey: keys.projects })
    navigate('/')
  }

  return (
    <>
      <UnsavedChangesGuard dirty={dirty} />
      <EditorHeader help="overview" title="Project settings" subtitle={project.name} dirty={dirty} onSave={save} onDiscard={() => { reset(); setError(null) }} />
      <Box sx={{ p: 3, maxWidth: 820 }}>
        <ErrorSummary error={error} />
        {errorText(error, 'allowCircularReferences') && <Alert severity="warning" sx={{ mb: 2 }}>{errorText(error, 'allowCircularReferences')}</Alert>}
        <Card variant="outlined">
          <CardContent>
            <ProjectForm value={draft} onChange={setDraft} error={error} />
          </CardContent>
        </Card>
        <ValueClassSettings value={draft} onChange={setDraft} error={error} />
        <Stack direction="row" spacing={2} sx={{ mt: 3 }}>
          <Card variant="outlined" sx={{ flex: 1 }}>
            <CardContent>
              <Typography variant="h4">{project.endpointCount}</Typography>
              <Typography color="text.secondary">endpoints</Typography>
            </CardContent>
          </Card>
          <Card variant="outlined" sx={{ flex: 1 }}>
            <CardContent>
              <Typography variant="h4">{project.payloadCount}</Typography>
              <Typography color="text.secondary">payloads</Typography>
            </CardContent>
          </Card>
          <Card variant="outlined" sx={{ flex: 2 }}>
            <CardContent>
              <Typography color="text.secondary">Last changed</Typography>
              <Typography>{new Date(project.updatedAt).toLocaleString()}</Typography>
            </CardContent>
          </Card>
        </Stack>
        <Stack direction="row" spacing={2} sx={{ mt: 4 }}>
          <Button variant="outlined" startIcon={<FileDownloadIcon />} component="a" href={downloads.exportProject(project.id)} download>
            Export project (JSON)
          </Button>
          <Box sx={{ flex: 1 }} />
          {access.can('PROJECT_DELETE') && !project.draft && (deleteNeedsApproval
            ? <Button color="error" variant="outlined" disabled={!access.can('CHANGE_SUBMIT') || !!project.openChange} onClick={() => setAskDelete(true)}>Ask to delete…</Button>
            : <Button color="error" variant="outlined" onClick={() => setConfirmDelete(true)}>Delete project…</Button>)}
        </Stack>
      </Box>
      <StartChangeDialog project={project} kind="DELETE" open={askDelete} onClose={() => setAskDelete(false)} />
      <ConfirmDialog open={confirmDelete} title={`Delete ${project.name}?`} onConfirm={remove} onClose={() => setConfirmDelete(false)}>
        All its endpoints, payloads and rules are deleted. This cannot be undone.
      </ConfirmDialog>
    </>
  )
}

/**
 * How the generated value classes (one per payload) look: a class-name suffix (OrderVO), their package, and classes
 * with getters and setters or Java records. The API spec keeps the payload names; only the Java code changes.
 */
function ValueClassSettings({ value, onChange, error }: { value: ProjectRequest; onChange: (v: ProjectRequest) => void; error: unknown }) {
  const suffix = (value.dtoSuffix ?? '').trim()
  const pkg = (value.dtoPackage ?? '').trim() || 'dto'
  const records = value.dtoStyle === 'RECORD'
  const example = `Order${suffix}`
  return (
    <Card variant="outlined" sx={{ mt: 3 }}>
      <CardContent>
        <Typography variant="subtitle1" sx={{ fontWeight: 600 }}>Generated value classes</Typography>
        <Typography variant="body2" color="text.secondary" sx={{ mb: 2 }}>
          The Java class made for each payload. Only the generated code changes: the API spec keeps the payload names.
        </Typography>
        <Stack direction="row" spacing={2} sx={{ flexWrap: 'wrap', rowGap: 2 }}>
          <TextField label="Class name suffix" value={value.dtoSuffix ?? ''} placeholder="none" sx={{ width: 180 }}
            onChange={(e) => onChange({ ...value, dtoSuffix: e.target.value })}
            error={!!errorText(error, 'dtoSuffix')} helperText={errorText(error, 'dtoSuffix') ?? 'e.g. VO gives OrderVO'} />
          <TextField label="Package" value={value.dtoPackage ?? ''} sx={{ width: 220 }}
            onChange={(e) => onChange({ ...value, dtoPackage: e.target.value })}
            error={!!errorText(error, 'dtoPackage')} helperText={errorText(error, 'dtoPackage') ?? `${value.basePackage || 'com.example'}.${pkg}`} />
          <TextField select label="Written as" value={value.dtoStyle ?? 'CLASS'} sx={{ width: 300 }}
            onChange={(e) => onChange({ ...value, dtoStyle: e.target.value as DtoStyle })}
            helperText={records ? 'Immutable, with a withX(...) copy method per field' : 'Private fields, getters and setters'}>
            <MenuItem value="CLASS">Classes with getters and setters</MenuItem>
            <MenuItem value="RECORD">Java records</MenuItem>
          </TextField>
        </Stack>
        <Box aria-label="Example value class" sx={{ mt: 2, p: 1.5, bgcolor: 'grey.50', borderRadius: 1, fontFamily: 'monospace', fontSize: 13, whiteSpace: 'pre' }}>
          {records
            ? `package ${value.basePackage || 'com.example'}.${pkg};\n\npublic record ${example}(UUID id, Money${suffix} total, …) {\n    public ${example} withTotal(Money${suffix} total) { … }\n}`
            : `package ${value.basePackage || 'com.example'}.${pkg};\n\npublic class ${example} {\n    private UUID id;\n    public UUID getId() { … }\n    public void setId(UUID id) { … }\n}`}
        </Box>
      </CardContent>
    </Card>
  )
}
