import { useState } from 'react'
import { useParams } from 'react-router'
import { useQueryClient } from '@tanstack/react-query'
import { Autocomplete, Box, Button, Chip, Stack, TextField, Typography } from '@mui/material'
import AutoFixHighOutlinedIcon from '@mui/icons-material/AutoFixHighOutlined'
import { api } from '../api/client'
import { keys } from '../api/hooks'
import { CONSTRAINT_LABEL, fieldConstraints, type Field, type FieldConstraint, type FieldType } from '../api/types'
import { ErrorCodePicker } from '../components/errors/ErrorCodes'
import { ErrorSummary } from '../components/ErrorSummary'
import { TranslationsEditor } from '../components/languages/TranslationsEditor'
import { mono } from '../theme'

const NUMERIC: FieldType[] = ['INTEGER', 'LONG', 'NUMBER', 'DECIMAL']

function numberOrNull(s: string): number | null {
  return s.trim() === '' || Number.isNaN(Number(s)) ? null : Number(s)
}

/** A field's details and constraints: description, example, format, limits, pattern, allowed values and error codes. */
export function FieldConstraints({ field: f, onChange, err }: {
  field: Field
  onChange: (patch: Partial<Field>) => void
  err: (key: string) => string | undefined
}) {
  const valueType = f.type === 'ARRAY' ? f.itemType : f.type
  const isString = valueType === 'STRING'
  const isNumeric = !!valueType && NUMERIC.includes(valueType)
  const hasLength = f.type === 'STRING' || f.type === 'ARRAY'
  const num = (key: 'minLength' | 'maxLength' | 'minimum' | 'maximum', label: string) => (
    <TextField label={label} type="number" value={f[key] ?? ''} onChange={(e) => onChange({ [key]: numberOrNull(e.target.value) })}
      error={!!err(key)} helperText={err(key)} sx={{ maxWidth: 160 }} />
  )
  return (
    <Stack spacing={2} sx={{ py: 2 }}>
      <Stack direction="row" spacing={2}>
        <TextField label="Label" placeholder="e.g. Customer number" value={f.label ?? ''} onChange={(e) => onChange({ label: e.target.value })}
          error={!!err('label')} helperText={err('label') ?? 'A display name, beside the name in code'} sx={{ maxWidth: 240 }} />
        <TextField label="Description" value={f.description ?? ''} onChange={(e) => onChange({ description: e.target.value })} error={!!err('description')} helperText={err('description')} />
        <TextField label="Example" value={f.example ?? ''} onChange={(e) => onChange({ example: e.target.value })} sx={{ maxWidth: 220 }} />
        <TextField label="Format" placeholder="email, uri, …" value={f.format ?? ''} onChange={(e) => onChange({ format: e.target.value })} sx={{ maxWidth: 180 }}
          error={!!err('format')} helperText={err('format')} />
      </Stack>
      <Stack direction="row" spacing={2} sx={{ alignItems: 'flex-start' }}>
        {hasLength && num('minLength', f.type === 'ARRAY' ? 'Min items' : 'Min length')}
        {hasLength && num('maxLength', f.type === 'ARRAY' ? 'Max items' : 'Max length')}
        {isNumeric && num('minimum', 'Minimum')}
        {isNumeric && num('maximum', 'Maximum')}
        {isString && (
          <TextField label="Pattern (regex)" value={f.pattern ?? ''} onChange={(e) => onChange({ pattern: e.target.value })}
            error={!!err('pattern')} helperText={err('pattern')} slotProps={{ htmlInput: { style: { fontFamily: mono.fontFamily } } }} />
        )}
      </Stack>
      {isString && (
        <Autocomplete multiple freeSolo options={[]} value={f.enumValues}
          onChange={(_, v) => onChange({ enumValues: v as string[] })}
          renderValue={(values, getItemProps) => values.map((v, index) => <Chip label={v} {...getItemProps({ index })} key={v} />)}
          renderInput={(params) => (
            <TextField {...params} label="Allowed values" placeholder="Type a value and press Enter"
              error={!!err('enumValues')} helperText={err('enumValues') ?? 'Leave empty to allow any text'} />
          )} />
      )}
      <TranslationsEditor title="Label and description in other languages" value={f.translations} onChange={(translations) => onChange({ translations })}
        properties={[{ key: 'label', label: 'Label', english: f.label }, { key: 'description', label: 'Description', multiline: true, english: f.description }]} />
      <ConstraintCodes field={f} onChange={onChange} err={err} />
      <ErrorCodePicker value={f.errorCodeIds ?? []} onChange={(errorCodeIds) => onChange({ errorCodeIds })} error={err('errorCodeIds')}
        helperText="Further codes this field can fail with (in processing rules); Validate checks on the field use the first" />
    </Stack>
  )
}

/**
 * An error code for each basic rule the field has (required, lengths, pattern, range, allowed values, format). They
 * apply wherever the field is used; each API answers with its application's and repository's prefix in front.
 */
function ConstraintCodes({ field: f, onChange, err }: {
  field: Field
  onChange: (patch: Partial<Field>) => void
  err: (key: string) => string | undefined
}) {
  const { projectId } = useParams()
  const client = useQueryClient()
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<unknown>(null)
  const [note, setNote] = useState<string | null>(null)
  const rules = fieldConstraints(f)
  if (!projectId || !rules.length) return null
  const codes = f.constraintErrorCodeIds ?? {}
  const missing = rules.filter((r) => !codes[r])
  const set = (rule: FieldConstraint, id: string | undefined) => {
    const next = { ...codes }
    if (id) next[rule] = id
    else delete next[rule]
    onChange({ constraintErrorCodeIds: next })
  }
  const propose = async () => {
    setBusy(true)
    try {
      const r = await api.proposeErrorCodes(projectId, { ...f, constraintErrorCodeIds: codes })
      const next = { ...codes }
      for (const [rule, code] of Object.entries(r.codes)) if (code) next[rule as FieldConstraint] = code.id
      onChange({ constraintErrorCodeIds: next })
      await client.invalidateQueries({ queryKey: keys.errorCodes(projectId) })
      setNote([r.created.length ? `Created ${r.created.join(', ')}` : '', r.reused.length ? `reused ${r.reused.join(', ')}` : '']
        .filter(Boolean).join('; ') || null)
      setError(null)
    } catch (e) {
      setError(e)
    } finally {
      setBusy(false)
    }
  }
  return (
    <Box component="section" aria-label="Error code for each rule">
      <Stack direction="row" spacing={1} sx={{ alignItems: 'center', mb: 1 }}>
        <Typography variant="subtitle2">Error code for each rule</Typography>
        <Typography variant="caption" color="text.secondary">used wherever the field is; each API puts its application and repository code in front</Typography>
        <Box sx={{ flex: 1 }} />
        {missing.length > 0 && (
          <Button size="small" startIcon={<AutoFixHighOutlinedIcon />} disabled={busy} onClick={propose}>
            Propose codes ({missing.length})
          </Button>
        )}
      </Stack>
      <ErrorSummary error={error} />
      {note && <Typography variant="caption" color="text.secondary" role="status">{note}</Typography>}
      <Stack spacing={1}>
        {rules.map((rule) => (
          <Stack key={rule} direction="row" spacing={2} sx={{ alignItems: 'center' }}>
            <Typography variant="body2" sx={{ width: 150, flexShrink: 0 }}>{CONSTRAINT_LABEL[rule]}</Typography>
            <Box sx={{ flex: 1 }}>
              <ErrorCodePicker single label={`${CONSTRAINT_LABEL[rule]} code`} value={codes[rule] ? [codes[rule]!] : []}
                onChange={(ids) => set(rule, ids[0])} error={err(`constraintErrorCodeIds`)} />
            </Box>
          </Stack>
        ))}
      </Stack>
    </Box>
  )
}
