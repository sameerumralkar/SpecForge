import { DuplicateCancelled } from '../lib/duplicates'
import { Alert, AlertTitle, Typography } from '@mui/material'
import { ApiError } from '../api/client'

/** Lists every problem the server reported, so nothing is missed even if a field isn't on screen. */
export function ErrorSummary({ error, title }: { error: unknown; title?: string }) {
  // Someone was warned about a look-alike and chose not to save: nothing went wrong.
  if (!error || error instanceof DuplicateCancelled) return null
  if (!(error instanceof ApiError) || error.errors.length === 0) {
    return (
      <Alert severity="error" sx={{ mb: 2 }}>
        {error instanceof Error ? error.message : String(error)}
        <Reference error={error} />
      </Alert>
    )
  }
  return (
    <Alert severity="error" sx={{ mb: 2 }}>
      <AlertTitle>{title ?? `Not saved: ${error.errors.length} problem${error.errors.length === 1 ? '' : 's'}`}</AlertTitle>
      <ul style={{ margin: 0, paddingLeft: 18 }}>
        {error.errors.map((e, i) => (
          <li key={i}>
            <code>{e.field}</code>: {e.message}
          </li>
        ))}
      </ul>
      <Reference error={error} />
    </Alert>
  )
}

/** The request's id, so an administrator can find what happened in Administration -> Logs. */
function Reference({ error }: { error: unknown }) {
  if (!(error instanceof ApiError) || !error.requestId) return null
  return (
    <Typography variant="caption" component="div" color="text.secondary" sx={{ mt: 0.5 }}>
      Reference: <code>{error.requestId}</code>
    </Typography>
  )
}
