import { alpha, createTheme, lighten, type PaletteMode, type Theme } from '@mui/material'

/**
 * SpecForge's colours: "Hunter & Brass". A near-black green top bar with a brass accent, hunter-green actions and a
 * parchment page; the dark scheme keeps the identity with a leaf green on near-black. Green belongs to the brand and
 * its actions, so method chips (see MethodChip) use no green.
 */
const BRAND = {
  light: {
    bar: '#10241a', barText: '#efe9d8', accent: '#d4a72c',
    primary: '#14532d', primaryDark: '#123f24', primaryLight: '#2f6b46',
    page: '#f7f5ee', paper: '#ffffff', text: '#1c2a22', muted: '#5f655c', divider: '#e5e0d2',
  },
  dark: {
    bar: '#09120d', barText: '#e2ece6', accent: '#d4a72c',
    primary: '#4ade80', primaryDark: '#22c55e', primaryLight: '#86efac',
    page: '#0f1712', paper: '#14201a', text: '#e2e8e4', muted: '#9aa8a0', divider: '#243329',
  },
} as const

export function buildTheme(mode: PaletteMode) {
  const c = BRAND[mode]
  const dark = mode === 'dark'
  return createTheme({
    palette: {
      mode,
      primary: { main: c.primary, dark: c.primaryDark, light: c.primaryLight, contrastText: dark ? '#0f1712' : '#ffffff' },
      secondary: { main: c.accent, contrastText: '#1c1a10' },
      background: { default: c.page, paper: c.paper },
      text: { primary: c.text, secondary: c.muted },
      divider: c.divider,
      // Pale greys used as backgrounds (code, table group rows): dark ones in the dark scheme, so text stays readable.
      ...(dark ? { grey: { 50: '#17241d', 100: '#1b2a22', 200: '#243329', 300: '#2f4036' } } : {}),
    },
    shape: { borderRadius: 6 },
    typography: { fontSize: 13 },
    components: {
      MuiAppBar: { styleOverrides: { root: { backgroundColor: c.bar, color: c.barText, backgroundImage: 'none' } } },
      MuiTextField: { defaultProps: { size: 'small', fullWidth: true } },
      MuiSelect: { defaultProps: { size: 'small' } },
      MuiButton: { defaultProps: { size: 'small' } },
      MuiIconButton: { defaultProps: { size: 'small' } },
      MuiChip: { defaultProps: { size: 'small' } },
      MuiTable: { defaultProps: { size: 'small' } },
      MuiTableCell: { styleOverrides: { head: { backgroundColor: dark ? '#17241d' : '#fbf9f3' } } },
    },
  })
}

/** The light scheme (tests and anything rendered outside the app's own provider). */
export const theme = buildTheme('light')

/** The colour a line found in a specification is highlighted with. */
export const focusLine = (mode: PaletteMode) => alpha(BRAND[mode].primary, mode === 'dark' ? 0.18 : 0.12)

/** A category colour (a tile's count or icon) made light enough to read on the dark page. */
export const onPage = (t: Theme, colour: string) => (t.palette.mode === 'dark' ? lighten(colour, 0.4) : colour)

export const mono = { fontFamily: 'ui-monospace, SFMono-Regular, Menlo, monospace' }
