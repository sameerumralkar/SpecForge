import { useState } from 'react'
import { Alert, Box, Button, Card, CardContent, Stack, TextField, ToggleButton, ToggleButtonGroup, Typography } from '@mui/material'
import LockOutlinedIcon from '@mui/icons-material/LockOutlined'
import { useQueryClient } from '@tanstack/react-query'
import { api } from '../../api/client'
import type { SignInMethod, UserSource } from '../../api/types'

const HINT: Record<UserSource, string> = {
  BUILTIN: 'Your SpecForge username and password.',
  LDAP: 'Your company (network) username and password.',
  BITBUCKET: 'Your Bitbucket username, and your password or an HTTP access token / app password.',
}

/** Sign in with a SpecForge account, the company directory (LDAP) or Bitbucket: whichever this server offers. */
export function SignInPage({ methods }: { methods: SignInMethod[] }) {
  const client = useQueryClient()
  const offered = methods.length ? methods : [{ source: 'BUILTIN' as UserSource, label: 'SpecForge account' }]
  const [source, setSource] = useState<UserSource>(() => (localStorage.getItem('sign-in-method') as UserSource) ?? offered[0].source)
  const chosen = offered.some((m) => m.source === source) ? source : offered[0].source
  const [username, setUsername] = useState('')
  const [password, setPassword] = useState('')
  const [error, setError] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)

  const submit = async (e: React.FormEvent) => {
    e.preventDefault()
    setBusy(true)
    setError(null)
    try {
      const me = await api.signIn(username.trim(), password, chosen)
      localStorage.setItem('sign-in-method', chosen)
      // Nothing cached from before belongs to this person.
      client.removeQueries({ predicate: (q) => q.queryKey[0] !== 'me' })
      client.setQueryData(['me'], me)
    } catch (err) {
      setError(err instanceof Error ? err.message : String(err))
      setPassword('')
    } finally {
      setBusy(false)
    }
  }

  return (
    <Box sx={{ minHeight: '100vh', display: 'grid', placeItems: 'center', bgcolor: 'grey.100', p: 2 }}>
      <Card sx={{ width: 420, maxWidth: '100%' }}>
        <CardContent sx={{ p: 4 }}>
          <Stack spacing={1} sx={{ alignItems: 'center', mb: 3 }}>
            <LockOutlinedIcon color="primary" />
            <Typography variant="h5" component="h1">Sign in to SpecForge</Typography>
          </Stack>
          <form onSubmit={submit}>
            <Stack spacing={2}>
              {offered.length > 1 && (
                <ToggleButtonGroup exclusive fullWidth size="small" value={chosen} onChange={(_, v) => v && setSource(v)} aria-label="Sign in with">
                  {offered.map((m) => <ToggleButton key={m.source} value={m.source} sx={{ textTransform: 'none' }}>{m.label}</ToggleButton>)}
                </ToggleButtonGroup>
              )}
              <Typography variant="body2" color="text.secondary">{HINT[chosen]}</Typography>
              {error && <Alert severity="error">{error}</Alert>}
              <TextField label="Username" value={username} onChange={(e) => setUsername(e.target.value)} autoFocus autoComplete="username" required />
              <TextField label="Password" type="password" value={password} onChange={(e) => setPassword(e.target.value)} autoComplete="current-password" required />
              <Button type="submit" variant="contained" size="large" disabled={busy || !username.trim() || !password}>
                {busy ? 'Signing in…' : 'Sign in'}
              </Button>
            </Stack>
          </form>
        </CardContent>
      </Card>
    </Box>
  )
}
