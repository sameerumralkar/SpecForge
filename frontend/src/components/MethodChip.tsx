import { Chip } from '@mui/material'
import type { Endpoint } from '../api/types'

const METHOD_COLORS: Record<string, string> = {
  // No green: green is SpecForge's own colour (buttons, links), so a method never looks like an action.
  GET: '#0e7490', POST: '#1565c0', PUT: '#c2410c', PATCH: '#6d28d9', DELETE: '#b91c1c', HEAD: '#546e7a', OPTIONS: '#546e7a',
  SEND: '#a16207', RECEIVE: '#4527a0',
}

export function MethodChip({ endpoint }: { endpoint: Pick<Endpoint, 'kind' | 'httpMethod' | 'operation'> }) {
  const label = (endpoint.kind === 'REST' ? endpoint.httpMethod : endpoint.operation) ?? '?'
  return (
    <Chip
      label={label}
      sx={{ bgcolor: METHOD_COLORS[label] ?? '#757575', color: '#fff', fontWeight: 600, fontSize: 10, height: 18, minWidth: 64, '& .MuiChip-label': { px: 0.75 } }}
    />
  )
}
