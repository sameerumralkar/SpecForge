import { Autocomplete, Card, CardContent, Chip, MenuItem, Stack, TextField, Typography } from '@mui/material'
import type { AsyncOperation, EndpointKind, EndpointRequest, HttpMethod, MessagingProtocol, SecurityScheme } from '../api/types'
import { errorText } from '../lib/errors'
import { syncPathParams } from '../lib/paths'
import { mono } from '../theme'
import { useReferenceData } from '../api/hooks'
import type { ReferenceValue } from '../api/types'

const METHODS: HttpMethod[] = ['GET', 'POST', 'PUT', 'PATCH', 'DELETE', 'HEAD', 'OPTIONS']
const SECURITY: SecurityScheme[] = ['BEARER_JWT', 'API_KEY', 'BASIC', 'OAUTH2']


/** Definition tab: name, text, tags and the route (method + path, or channel). */
export function EndpointDefinition({ value, onChange, allTags, error }: {
  value: EndpointRequest
  onChange: (value: EndpointRequest) => void
  allTags: string[]
  error: unknown
}) {
  const err = (f: string) => errorText(error, f)
  const lists = useReferenceData().data
  const set = <K extends keyof EndpointRequest>(key: K, v: EndpointRequest[K]) => onChange({ ...value, [key]: v })

  /** Carries over what fits the other kind (the body becomes the message and back) and fills in defaults. */
  const switchKind = (kind: EndpointKind) => {
    if (kind === value.kind) return
    const headers = value.parameters.filter((p) => p.location === 'HEADER')
    onChange(kind === 'ASYNC'
      ? { ...value, kind, parameters: headers, operation: value.operation ?? 'RECEIVE', protocol: value.protocol ?? 'KAFKA',
          channel: value.channel ?? value.name.replace(/([a-z0-9])([A-Z])/g, '$1.$2').toLowerCase(),
          messagePayloadId: value.messagePayloadId ?? value.requestPayloadId ?? null }
      : { ...value, kind, parameters: headers, httpMethod: value.httpMethod ?? 'POST', path: value.path ?? '/',
          requestPayloadId: value.requestPayloadId ?? value.messagePayloadId ?? null,
          responses: value.responses.length ? value.responses : [{ statusCode: '200', description: 'OK', payloadId: null }] })
  }
  // Sync parameters when the user leaves the field, not per keystroke: half-typed paths would drop parameters and lose their settings.
  const syncParams = () => onChange({ ...value, parameters: syncPathParams(value.path, value.parameters) })

  return (
    <Stack spacing={3}>
      <Card variant="outlined">
        <CardContent>
          <Stack spacing={2}>
            <TextField label="Name (operation id)" value={value.name} onChange={(e) => set('name', e.target.value)}
              error={!!err('name')} helperText={err('name') ?? 'lowerCamelCase; becomes the Java method name'} />
            <TextField label="Summary" value={value.summary ?? ''} onChange={(e) => set('summary', e.target.value)}
              error={!!err('summary')} helperText={err('summary')} />
            <TextField label="Description" multiline minRows={3} value={value.description ?? ''} onChange={(e) => set('description', e.target.value)}
              error={!!err('description')} helperText={err('description')} />
            <Autocomplete multiple freeSolo options={allTags} value={value.tags} onChange={(_, tags) => set('tags', tags as string[])}
              renderValue={(tags, getItemProps) => tags.map((t, index) => <Chip label={t} {...getItemProps({ index })} key={t} />)}
              renderInput={(params) => <TextField {...params} label="Tags" helperText="The first tag groups the endpoint in the sidebar and the spec" />} />
            <OwnershipSelects applications={lists?.applications} repositories={lists?.repositories} errors={err}
              application={value.application ?? ''} repository={value.repository ?? ''}
              onChange={(application, repository) => onChange({ ...value, application, repository })} />
          </Stack>
        </CardContent>
      </Card>

      <Card variant="outlined">
        <CardContent>
          <Stack direction="row" spacing={2} sx={{ mb: 2, alignItems: 'center' }}>
            <TextField select label="Kind" value={value.kind} sx={{ maxWidth: 220 }} onChange={(e) => switchKind(e.target.value as EndpointKind)}>
              <MenuItem value="REST">REST (OpenAPI)</MenuItem>
              <MenuItem value="ASYNC">Async (AsyncAPI)</MenuItem>
            </TextField>
            <Typography variant="body2" color="text.secondary">
              Switching keeps the name, text, tags, rules and payload; settings of the other kind are set when you save.
            </Typography>
          </Stack>
          {value.kind === 'REST' ? (
            <Stack spacing={2}>
              <Stack direction="row" spacing={2}>
                <TextField select label="Method" value={value.httpMethod ?? ''} sx={{ maxWidth: 150 }}
                  onChange={(e) => set('httpMethod', e.target.value as HttpMethod)} error={!!err('httpMethod')} helperText={err('httpMethod')}>
                  {METHODS.map((m) => <MenuItem key={m} value={m}>{m}</MenuItem>)}
                </TextField>
                <TextField label="Path" value={value.path ?? ''} onChange={(e) => set('path', e.target.value)} onBlur={syncParams}
                  slotProps={{ htmlInput: { style: { fontFamily: mono.fontFamily } } }}
                  error={!!err('path')} helperText={err('path') ?? 'Each {name} becomes a path parameter (see Request/Response)'} />
              </Stack>
              <Autocomplete multiple options={SECURITY} value={value.security} onChange={(_, v) => set('security', v)}
                renderInput={(params) => <TextField {...params} label="Security" helperText="Leave empty for a public endpoint" />} />
            </Stack>
          ) : (
            <Stack direction="row" spacing={2}>
              <TextField select label="Operation" value={value.operation ?? ''} sx={{ maxWidth: 200 }}
                onChange={(e) => set('operation', e.target.value as AsyncOperation)} error={!!err('operation')} helperText={err('operation')}>
                <MenuItem value="RECEIVE">RECEIVE (listen)</MenuItem>
                <MenuItem value="SEND">SEND (publish)</MenuItem>
              </TextField>
              <TextField label="Channel / topic" value={value.channel ?? ''} onChange={(e) => set('channel', e.target.value)}
                slotProps={{ htmlInput: { style: { fontFamily: mono.fontFamily } } }}
                error={!!err('channel')} helperText={err('channel')} />
              <TextField select label="Protocol" value={value.protocol ?? ''} sx={{ maxWidth: 160 }}
                onChange={(e) => set('protocol', e.target.value as MessagingProtocol)} error={!!err('protocol')} helperText={err('protocol')}>
                {(['KAFKA', 'JMS', 'AMQP'] as const).map((p) => <MenuItem key={p} value={p}>{p}</MenuItem>)}
              </TextField>
            </Stack>
          )}
        </CardContent>
      </Card>
    </Stack>
  )
}

/**
 * One of the admin lists (applications, repositories) as a drop-down. A retired value stays selectable only on the
 * endpoint that already has it.
 */
export function AssignmentSelect({ label, values, value, onChange, error, hint }: {
  label: string
  values: ReferenceValue[] | undefined
  value: string
  onChange: (v: string) => void
  error?: string
  hint: string
}) {
  const options = (values ?? []).filter((v) => v.active || v.code === value)
  const unknown = value && !options.some((v) => v.code === value)
  return (
    <TextField select fullWidth label={label} value={value} onChange={(e) => onChange(e.target.value)}
      error={!!error} helperText={error ?? (values && values.length === 0 ? 'None yet: an admin adds them under Administration' : hint)}
      slotProps={{ select: { displayEmpty: true }, inputLabel: { shrink: true } }}>
      <MenuItem value=""><em>None</em></MenuItem>
      {unknown && <MenuItem value={value}>{value}</MenuItem>}
      {options.map((v) => (
        <MenuItem key={v.id} value={v.code}>{v.label ? `${v.code} – ${v.label}` : v.code}{v.active ? '' : ' (retired)'}</MenuItem>
      ))}
    </TextField>
  )
}

/**
 * The endpoint's application and repository, kept in step: choosing an application offers its repositories (and those of
 * no application); choosing a repository of an application sets that application; changing the application drops a
 * repository of another one.
 */
export function OwnershipSelects({ applications, repositories, application, repository, onChange, errors }: {
  applications: ReferenceValue[] | undefined
  repositories: ReferenceValue[] | undefined
  application: string
  repository: string
  onChange: (application: string, repository: string) => void
  errors?: (field: string) => string | undefined
}) {
  const ownerOf = (code: string) => repositories?.find((r) => r.code === code)?.application ?? ''
  const offered = (repositories ?? []).filter((r) => !application || !r.application || r.application === application || r.code === repository)
  return (
    <Stack direction="row" spacing={2}>
      <AssignmentSelect label="Application" values={applications} value={application}
        onChange={(a) => onChange(a, repository && ownerOf(repository) && ownerOf(repository) !== a ? '' : repository)}
        error={errors?.('application')} hint="The application this endpoint belongs to" />
      <AssignmentSelect label="Repository" values={offered} value={repository}
        onChange={(r) => onChange(ownerOf(r) || application, r)}
        error={errors?.('repository')} hint={application ? `Repositories of ${application}, and those of no application` : 'Where its code lives'} />
    </Stack>
  )
}
