import { useState } from 'react'
import { Alert, Button, Stack, TextField } from '@mui/material'
import { api, ApiError } from '../../api/client'

/** Changes the signed-in person's own password: at least 10 characters, letters and digits, not the username. */
export function ChangePasswordForm({ onDone, onCancel }: { onDone: () => void; onCancel?: () => void }) {
  const [current, setCurrent] = useState('')
  const [next, setNext] = useState('')
  const [again, setAgain] = useState('')
  const [error, setError] = useState<unknown>(null)
  const mismatch = again.length > 0 && next !== again
  const fieldError = (f: string) => (error instanceof ApiError ? error.errorFor(f) : undefined)

  const submit = async (e: React.FormEvent) => {
    e.preventDefault()
    try {
      await api.changePassword(current, next)
      onDone()
    } catch (err) {
      setError(err)
    }
  }

  return (
    <form onSubmit={submit}>
      <Stack spacing={2}>
        {!!error && !(error instanceof ApiError && error.errors.length > 0) && <Alert severity="error">{error instanceof Error ? error.message : String(error)}</Alert>}
        <TextField label="Current password" type="password" value={current} onChange={(e) => setCurrent(e.target.value)} autoComplete="current-password"
          error={!!fieldError('currentPassword') || !!fieldError('password')} helperText={fieldError('currentPassword') ?? fieldError('password')} required />
        <TextField label="New password" type="password" value={next} onChange={(e) => setNext(e.target.value)} autoComplete="new-password"
          error={!!fieldError('newPassword')} helperText={fieldError('newPassword') ?? 'At least 10 characters, with letters and digits'} required />
        <TextField label="New password again" type="password" value={again} onChange={(e) => setAgain(e.target.value)} autoComplete="new-password"
          error={mismatch} helperText={mismatch ? "Doesn't match" : ' '} required />
        <Stack direction="row" spacing={1} sx={{ justifyContent: 'flex-end' }}>
          {onCancel && <Button onClick={onCancel}>Cancel</Button>}
          <Button type="submit" variant="contained" disabled={!current || !next || next !== again}>Change password</Button>
        </Stack>
      </Stack>
    </form>
  )
}
