import { StrictMode, useMemo, type ReactNode } from 'react'
import { createRoot } from 'react-dom/client'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { CssBaseline, ThemeProvider } from '@mui/material'
import { RouterProvider } from 'react-router/dom'
import { router } from './router'
import { buildTheme } from './theme'
import { useColorMode } from './lib/colorMode'

const queryClient = new QueryClient({
  defaultOptions: { queries: { retry: 1, refetchOnWindowFocus: false } },
})

/** The app's colours, light or dark as chosen in the Help menu (or as this computer is set). */
function AppTheme({ children }: { children: ReactNode }) {
  const mode = useColorMode()
  const theme = useMemo(() => buildTheme(mode), [mode])
  return <ThemeProvider theme={theme}><CssBaseline />{children}</ThemeProvider>
}

createRoot(document.getElementById('root')!).render(
  <StrictMode>
    <QueryClientProvider client={queryClient}>
      <AppTheme>
        <RouterProvider router={router} />
      </AppTheme>
    </QueryClientProvider>
  </StrictMode>,
)
