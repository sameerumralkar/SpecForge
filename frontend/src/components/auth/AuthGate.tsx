import { useEffect, type ReactNode } from 'react'
import { Alert, Box, Button, Card, CardContent, CircularProgress, Typography } from '@mui/material'
import { useQueryClient } from '@tanstack/react-query'
import { useMe } from '../../api/hooks'
import { SIGNED_OUT_EVENT } from '../../api/client'
import { SignInPage } from './SignInPage'
import { ChangePasswordForm } from './ChangePasswordForm'

/**
 * Shows the app only to someone signed in (when sign-in is on): otherwise the sign-in page. Someone whose password was
 * set by an admin (or is the first admin's) changes it first. If the session ends, the next refused call brings the
 * sign-in page back.
 */
export function AuthGate({ children }: { children: ReactNode }) {
  const me = useMe()
  const client = useQueryClient()
  useEffect(() => {
    const signedOut = () => client.invalidateQueries({ queryKey: ['me'] })
    window.addEventListener(SIGNED_OUT_EVENT, signedOut)
    return () => window.removeEventListener(SIGNED_OUT_EVENT, signedOut)
  }, [client])

  if (me.isPending) return <Box sx={{ display: 'grid', placeItems: 'center', height: '100vh' }}><CircularProgress /></Box>
  if (me.isError || !me.data) {
    return (
      <Box sx={{ p: 4 }}>
        <Alert severity="error" action={<Button onClick={() => me.refetch()}>Try again</Button>}>SpecForge can't be reached just now.</Alert>
      </Box>
    )
  }
  if (me.data.authEnabled && !me.data.signedIn) return <SignInPage methods={me.data.methods} />
  if (me.data.user?.mustChangePassword) {
    return (
      <Box sx={{ minHeight: '100vh', display: 'grid', placeItems: 'center', bgcolor: 'grey.100', p: 2 }}>
        <Card sx={{ width: 440, maxWidth: '100%' }}>
          <CardContent sx={{ p: 4 }}>
            <Typography variant="h5" component="h1" gutterBottom>Choose your own password</Typography>
            <Typography variant="body2" color="text.secondary" sx={{ mb: 2 }}>
              Your password was set by an administrator. Choose your own before you go on.
            </Typography>
            <ChangePasswordForm onDone={() => client.invalidateQueries({ queryKey: ['me'] })} />
          </CardContent>
        </Card>
      </Box>
    )
  }
  return <>{children}</>
}
