import { Autocomplete, Chip, MenuItem, Stack, TextField, Typography } from '@mui/material'
import { useReferenceData } from '../../api/hooks'
import type { Capability, ReferenceValue } from '../../api/types'

export interface Classification {
  channels: string[]
  segments: string[]
  entities: string[]
}

export const NO_CLASSIFICATION: Classification = { channels: [], segments: [], entities: [] }

const KINDS = [
  { key: 'channels', label: 'Channel', plural: 'Channels' },
  { key: 'segments', label: 'Segment', plural: 'Segments' },
  { key: 'entities', label: 'Entity', plural: 'Entities' },
] as const

const describe = (v: ReferenceValue | undefined, code: string) => (v?.label ? `${code} – ${v.label}` : code)

/**
 * Picks a capability's channels, segments and entities, several of each, from the lists admins keep. A retired value the
 * capability already has stays (marked), but can't be newly picked.
 */
export function ClassificationPicker({ value, onChange, errors }: {
  value: Classification
  onChange: (v: Classification) => void
  errors?: (field: string) => string | undefined
}) {
  const data = useReferenceData().data
  return (
    <Stack spacing={2}>
      {KINDS.map((k) => {
        const all = data?.[k.key] ?? []
        const byCode = new Map(all.map((v) => [v.code, v]))
        const options = all.filter((v) => v.active || value[k.key].includes(v.code)).map((v) => v.code)
        return (
          <Autocomplete key={k.key} multiple options={options} value={value[k.key]} filterSelectedOptions
            onChange={(_, codes) => onChange({ ...value, [k.key]: codes })}
            getOptionLabel={(code) => describe(byCode.get(code), code)}
            renderOption={(props, code) => {
              const { key, ...rest } = props as typeof props & { key: string }
              return <li key={key} {...rest}>{describe(byCode.get(code), code)}</li>
            }}
            renderValue={(codes, getItemProps) => codes.map((code, index) => {
              const { key, ...rest } = getItemProps({ index })
              const retired = byCode.get(code)?.active === false
              return <Chip key={key} {...rest} size="small" label={retired ? `${code} (retired)` : code} title={byCode.get(code)?.label ?? undefined} />
            })}
            renderInput={(params) => (
              <TextField {...params} label={`${k.plural} (optional)`} error={!!errors?.(k.key)}
                helperText={errors?.(k.key) ?? (all.length ? undefined : 'An admin adds the values under Administration')} />
            )} />
        )
      })}
    </Stack>
  )
}

/** A capability's channels, segments and entities, as chips. Nothing when it has none. */
export function ClassificationChips({ capability }: { capability: Pick<Capability, 'channels' | 'segments' | 'entities'> }) {
  const data = useReferenceData().data
  const rows = KINDS.map((k) => ({ ...k, codes: capability[k.key] ?? [], values: new Map((data?.[k.key] ?? []).map((v) => [v.code, v])) }))
    .filter((r) => r.codes.length > 0)
  if (!rows.length) return null
  return (
    <Stack spacing={0.5} sx={{ mt: 1.5 }} aria-label="Classification">
      {rows.map((r) => (
        <Stack key={r.key} direction="row" spacing={0.5} sx={{ alignItems: 'center', flexWrap: 'wrap', rowGap: 0.5 }}>
          <Typography variant="caption" color="text.secondary" sx={{ width: 64 }}>{r.label}</Typography>
          {r.codes.map((c) => <Chip key={c} size="small" variant="outlined" label={c} title={r.values.get(c)?.label ?? undefined} />)}
        </Stack>
      ))}
    </Stack>
  )
}

/** Filters a list of capabilities by channel, segment and entity. */
export function ClassificationFilter({ value, onChange }: { value: Classification; onChange: (v: Classification) => void }) {
  const data = useReferenceData().data
  return (
    <Stack direction="row" spacing={1} aria-label="Filter by classification">
      {KINDS.map((k) => (
        <TextField key={k.key} select size="small" label={k.label} sx={{ minWidth: 130 }}
          value={value[k.key]} onChange={(e) => onChange({ ...value, [k.key]: e.target.value as unknown as string[] })}
          slotProps={{ select: { multiple: true, renderValue: (s) => (s as string[]).join(', ') } }}>
          {(data?.[k.key] ?? []).map((v) => <MenuItem key={v.code} value={v.code}>{describe(v, v.code)}</MenuItem>)}
        </TextField>
      ))}
    </Stack>
  )
}

/** Whether a capability has at least one of the chosen values of each kind that has any chosen. */
export function matchesClassification(c: Pick<Capability, 'channels' | 'segments' | 'entities'>, filter: Classification) {
  return KINDS.every((k) => filter[k.key].length === 0 || filter[k.key].some((code) => (c[k.key] ?? []).includes(code)))
}

export const isFiltering = (f: Classification) => f.channels.length + f.segments.length + f.entities.length > 0
