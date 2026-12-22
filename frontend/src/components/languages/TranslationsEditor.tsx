import { useState } from 'react'
import { Box, Button, Chip, Collapse, Stack, Table, TableBody, TableCell, TableHead, TableRow, TextField, Typography } from '@mui/material'
import TranslateIcon from '@mui/icons-material/Translate'
import { LANGUAGES, translatedCount, type Translations } from '../../lib/languages'

export interface TranslatedProperty {
  key: string
  label: string
  multiline?: boolean
  /** The English text, shown as a reminder of what to translate. */
  english?: string | null
}

/**
 * The same text in Thai, Bahasa Indonesia, Malay, Chinese (Simplified) and Vietnamese: one row per language, one
 * column per property. Collapsed by default, with how many languages are done; typed in, never machine-translated.
 */
export function TranslationsEditor({ value, onChange, properties, title = 'Other languages', defaultOpen = false }: {
  value: Translations | null | undefined
  onChange: (next: Translations) => void
  properties: TranslatedProperty[]
  title?: string
  defaultOpen?: boolean
}) {
  const [open, setOpen] = useState(defaultOpen)
  const keys = properties.map((p) => p.key)
  const done = translatedCount(value, keys)
  const set = (lang: string, key: string, text: string) => {
    const next: Translations = { ...(value ?? {}) }
    const texts = { ...(next[lang] ?? {}) }
    if (text === '') delete texts[key]
    else texts[key] = text
    if (Object.keys(texts).length) next[lang] = texts
    else delete next[lang]
    onChange(next)
  }
  return (
    <Box component="section" aria-label={title}>
      <Stack direction="row" spacing={1} sx={{ alignItems: 'center' }}>
        <Button size="small" startIcon={<TranslateIcon />} onClick={() => setOpen(!open)} aria-expanded={open}>{title}</Button>
        <Chip size="small" variant="outlined" color={done === LANGUAGES.length ? 'success' : 'default'}
          label={`${done} of ${LANGUAGES.length} languages`} />
      </Stack>
      <Collapse in={open} unmountOnExit>
        <Table size="small" aria-label={`${title}: translations`} sx={{ mt: 1 }}>
          <TableHead>
            <TableRow>
              <TableCell sx={{ width: 170 }}>Language</TableCell>
              {properties.map((p) => (
                <TableCell key={p.key}>
                  {p.label}
                  {p.english && <Typography variant="caption" color="text.secondary" sx={{ display: 'block' }}>English: {p.english}</Typography>}
                </TableCell>
              ))}
            </TableRow>
          </TableHead>
          <TableBody>
            {LANGUAGES.map((l) => (
              <TableRow key={l.tag}>
                <TableCell>
                  <Typography variant="body2">{l.name}</Typography>
                  <Typography variant="caption" color="text.secondary" lang={l.tag}>{l.native}</Typography>
                </TableCell>
                {properties.map((p) => (
                  <TableCell key={p.key}>
                    <TextField size="small" fullWidth multiline={p.multiline} maxRows={4} value={value?.[l.tag]?.[p.key] ?? ''}
                      onChange={(e) => set(l.tag, p.key, e.target.value)}
                      slotProps={{ htmlInput: { lang: l.tag, 'aria-label': `${p.label} in ${l.name}` } }} />
                  </TableCell>
                ))}
              </TableRow>
            ))}
          </TableBody>
        </Table>
      </Collapse>
    </Box>
  )
}
