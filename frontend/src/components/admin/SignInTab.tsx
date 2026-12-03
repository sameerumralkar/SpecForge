import { Alert, Box, Card, CardContent, Chip, Stack, Typography } from '@mui/material'
import { useAccess } from '../../lib/access'

/** How people sign in here, and where that is set (the server's specforge.yml: these are not changed from the page). */
export function SignInTab() {
  const { me } = useAccess()
  const on = new Set(me.methods.map((m) => m.source))
  const rows: { source: 'BUILTIN' | 'LDAP' | 'BITBUCKET'; title: string; text: string; keys: string }[] = [
    { source: 'BUILTIN', title: 'SpecForge accounts', keys: 'always on',
      text: 'Users made on the Users tab, with a password SpecForge keeps (hashed). Locked for a while after repeated wrong passwords.' },
    { source: 'LDAP', title: 'Company directory (LDAP / Active Directory)', keys: 'specforge.auth.ldap.*',
      text: 'People sign in with their network username and password. First sign-in adds them as a user with the default role.' },
    { source: 'BITBUCKET', title: 'Bitbucket', keys: 'specforge.auth.bitbucket.*',
      text: 'People sign in with their Bitbucket username and password or access token (Data Center), or an app password (Cloud).' },
  ]
  return (
    <Stack spacing={2} sx={{ maxWidth: 900 }}>
      <Alert severity="info">
        Sign-in is set in the server's <code>specforge.yml</code> (or <code>application.yml</code>) under <code>specforge.auth</code>;
        restart SpecForge after changing it. See the user guide, “Sign-in, roles and approval”.
      </Alert>
      {rows.map((r) => (
        <Card key={r.source} variant="outlined">
          <CardContent>
            <Stack direction="row" spacing={1} sx={{ alignItems: 'center', mb: 0.5 }}>
              <Typography variant="subtitle1" sx={{ fontWeight: 600, flex: 1 }}>{r.title}</Typography>
              <Chip size="small" color={on.has(r.source) ? 'success' : 'default'} label={on.has(r.source) ? 'on' : 'off'} />
            </Stack>
            <Typography variant="body2" color="text.secondary">{r.text}</Typography>
            <Typography variant="caption" sx={{ fontFamily: 'monospace' }}>{r.keys}</Typography>
          </CardContent>
        </Card>
      ))}
      <Card variant="outlined">
        <CardContent>
          <Stack direction="row" spacing={1} sx={{ alignItems: 'center', mb: 0.5 }}>
            <Typography variant="subtitle1" sx={{ fontWeight: 600, flex: 1 }}>Four-eyes approval</Typography>
            <Chip size="small" color={me.approval ? 'success' : 'default'} label={me.approval ? 'on' : 'off'} />
          </Stack>
          <Typography variant="body2" color="text.secondary">
            Live projects and the shared library change only through changes a checker approves. Roles with “Change live projects
            directly” skip it. Set with <code>specforge.auth.four-eyes</code>.
          </Typography>
        </CardContent>
      </Card>
      <Box />
    </Stack>
  )
}
