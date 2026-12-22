import { alpha, createTheme, lighten, type PaletteMode, type Theme } from '@mui/material'

/**
 * SpecForge's colours: "Linen & Leaf". A cream top bar with a brass underline on the current section, leaf-green
 * actions and a warm off-white page; the dark scheme keeps the identity with a leaf green on near-black. Green belongs
 * to the brand and its actions, so method chips (see MethodChip) use no green.
 */
const BRAND = {
  light: {
    bar: '#fbf8f0', barText: '#2a3a2c', barBorder: '#ebe5d6', accent: '#a16207', accentText: '#ffffff',
    primary: '#3a7d44', primaryDark: '#2f6838', primaryLight: '#5a9a63',
    page: '#fbfaf6', paper: '#ffffff', text: '#2a3a2c', muted: '#62675c', divider: '#ebe6d9', head: '#fdfcf9',
    hero: 'radial-gradient(circle at 12% 20%, rgba(161,98,7,0.10) 0%, transparent 45%), linear-gradient(135deg, #f6f1e3 0%, #eef3e6 55%, #e2eedf 100%)',
    heroText: '#2a3a2c',
  },
  dark: {
    bar: '#09120d', barText: '#e2ece6', barBorder: '#1c2a22', accent: '#d4a72c', accentText: '#1c1a10',
    primary: '#4ade80', primaryDark: '#22c55e', primaryLight: '#86efac',
    page: '#0f1712', paper: '#14201a', text: '#e2e8e4', muted: '#9aa8a0', divider: '#243329', head: '#17241d',
    hero: 'radial-gradient(circle at 15% 20%, rgba(212,167,44,0.22) 0%, transparent 45%), linear-gradient(135deg, #10241a 0%, #1b4a2c 60%, #23603b 100%)',
    heroText: '#ffffff',
  },
} as const

/** The home page's banner: its background and text colour. */
export const hero = (mode: PaletteMode) => ({ background: BRAND[mode].hero, color: BRAND[mode].heroText })

export function buildTheme(mode: PaletteMode) {
  const c = BRAND[mode]
  const dark = mode === 'dark'
  return createTheme({
    palette: {
      mode,
      primary: { main: c.primary, dark: c.primaryDark, light: c.primaryLight, contrastText: dark ? '#0f1712' : '#ffffff' },
      secondary: { main: c.accent, contrastText: c.accentText },
      background: { default: c.page, paper: c.paper },
      text: { primary: c.text, secondary: c.muted },
      divider: c.divider,
      // Pale greys used as backgrounds (code, table group rows): dark ones in the dark scheme, so text stays readable.
      ...(dark ? { grey: { 50: '#17241d', 100: '#1b2a22', 200: '#243329', 300: '#2f4036' } } : {}),
    },
    shape: { borderRadius: 6 },
    typography: { fontSize: 13 },
    components: {
      MuiAppBar: { styleOverrides: { root: { backgroundColor: c.bar, color: c.barText, backgroundImage: 'none', borderBottom: `1px solid ${c.barBorder}` } } },
      MuiTextField: { defaultProps: { size: 'small', fullWidth: true } },
      MuiSelect: { defaultProps: { size: 'small' } },
      MuiButton: { defaultProps: { size: 'small' } },
      MuiIconButton: { defaultProps: { size: 'small' } },
      MuiChip: { defaultProps: { size: 'small' } },
      MuiTable: { defaultProps: { size: 'small' } },
      MuiTableCell: { styleOverrides: { head: { backgroundColor: c.head } } },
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
