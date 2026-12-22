import { useNavigate } from 'react-router'
import { Alert, Box, Card, CardActionArea, CircularProgress, Stack, Typography } from '@mui/material'
import Inventory2OutlinedIcon from '@mui/icons-material/Inventory2Outlined'
import LocalLibraryOutlinedIcon from '@mui/icons-material/LocalLibraryOutlined'
import ReportOutlinedIcon from '@mui/icons-material/ReportOutlined'
import ShortTextIcon from '@mui/icons-material/ShortText'
import { ScreenHelp } from '../help/ScreenHelp'
import VerifiedOutlinedIcon from '@mui/icons-material/VerifiedOutlined'
import SchemaOutlinedIcon from '@mui/icons-material/SchemaOutlined'
import { useQuery } from '@tanstack/react-query'
import { useLibrary } from '../../api/hooks'
import { registry, registryKeys } from '../../api/registry'
import { onPage } from '../../theme'

/** The shared library's front page: what it holds, how projects use it, and how it was made. */
export function LibraryOverview() {
  const library = useLibrary()
  const navigate = useNavigate()
  const canonicalFields = useQuery({ queryKey: registryKeys.list('FIELD', {}), queryFn: () => registry.list('FIELD', {}) })
  const canonicalObjects = useQuery({ queryKey: registryKeys.list('OBJECT', {}), queryFn: () => registry.list('OBJECT', {}) })
  if (!library.data) return <CircularProgress sx={{ m: 4 }} />
  const l = library.data
  const used = l.usage.length
  const cards = [
    { title: 'Object inventory', count: l.objects, path: 'inventory', icon: <Inventory2OutlinedIcon />, colour: '#9333ea' },
    { title: 'Field inventory', count: l.fields, path: 'fields', icon: <ShortTextIcon />, colour: '#db2777' },
    { title: 'Error codes', count: l.errorCodes, path: 'errors', icon: <ReportOutlinedIcon />, colour: '#ea580c' },
  ]
  const approved = (list?: { currentVersion: number | null }[]) => (list ?? []).filter((x) => x.currentVersion != null).length
  const canonicalCards = [
    { title: 'Canonical objects', list: canonicalObjects.data, path: '/intel/registry/objects', icon: <SchemaOutlinedIcon />, colour: '#0d9488' },
    { title: 'Canonical fields', list: canonicalFields.data, path: '/intel/registry/fields', icon: <VerifiedOutlinedIcon />, colour: '#2563eb' },
  ]
  return (
    <Box sx={{ p: 3, maxWidth: 1100 }}>
      <Stack direction="row" spacing={1} sx={{ alignItems: 'center' }}>
        <LocalLibraryOutlinedIcon color="primary" />
        <Typography variant="h5">Shared library</Typography>
        <ScreenHelp screen="library" />
      </Stack>
      <Typography variant="body2" color="text.secondary" sx={{ mb: 2 }}>
        One field inventory, object inventory and set of error codes for every project.
      </Typography>
      <Box role="list" aria-label="Library contents" sx={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fill, minmax(240px, 1fr))', gap: 2, mb: 3 }}>
        {cards.map((c) => (
          <Card key={c.title} role="listitem" variant="outlined" sx={{ borderRadius: 3, borderTop: 4, borderTopColor: c.colour }}>
            <CardActionArea onClick={() => navigate(c.path)} aria-label={`Open the library's ${c.title.toLowerCase()}`} sx={{ p: 2 }}>
              <Stack direction="row" spacing={1.5} sx={{ alignItems: 'center' }}>
                <Box sx={{ color: (t) => onPage(t, c.colour), display: 'flex', '& svg': { fontSize: 30 } }}>{c.icon}</Box>
                <Box>
                  <Typography sx={{ fontSize: 26, fontWeight: 700, lineHeight: 1.1 }}>{c.count}</Typography>
                  <Typography variant="body2" color="text.secondary">{c.title}</Typography>
                </Box>
              </Stack>
            </CardActionArea>
          </Card>
        ))}
      </Box>
      <Typography variant="subtitle1" sx={{ fontWeight: 600, mb: 1 }}>Canonical definitions</Typography>
      <Typography variant="body2" color="text.secondary" sx={{ mb: 1.5 }}>
        The organization's standard fields and objects, from the canonical registry: every one is listed, with its status. Only approved
        versions can be added to a project.
      </Typography>
      <Box role="list" aria-label="Canonical definitions" sx={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fill, minmax(240px, 1fr))', gap: 2, mb: 3 }}>
        {canonicalCards.map((c) => (
          <Card key={c.title} role="listitem" variant="outlined" sx={{ borderRadius: 3, borderTop: 4, borderTopColor: c.colour }}>
            <CardActionArea onClick={() => navigate(c.path)} aria-label={`Open the ${c.title.toLowerCase()}`} sx={{ p: 2 }}>
              <Stack direction="row" spacing={1.5} sx={{ alignItems: 'center' }}>
                <Box sx={{ color: (t) => onPage(t, c.colour), display: 'flex', '& svg': { fontSize: 30 } }}>{c.icon}</Box>
                <Box>
                  <Typography sx={{ fontSize: 26, fontWeight: 700, lineHeight: 1.1 }}>{c.list ? c.list.length : '…'}</Typography>
                  <Typography variant="body2" color="text.secondary">
                    {c.title}{c.list ? ` · ${approved(c.list)} approved` : ''}
                  </Typography>
                </Box>
              </Stack>
            </CardActionArea>
          </Card>
        ))}
      </Box>
      <Card variant="outlined" sx={{ p: 2.5, mb: 2 }}>
        <Typography variant="subtitle1" sx={{ fontWeight: 600, mb: 1 }}>How projects use it</Typography>
        <Box component="ul" sx={{ m: 0, pl: 2.5, '& li': { mb: 0.75 } }}>
          <li>In a project's Field inventory, Object inventory or Error codes, <b>Add from library…</b> copies items in. An object brings the objects it holds and the error codes its fields use.</li>
          <li>The copies belong to the project: change them freely. Changing the library doesn't change any project, so a project's specs and code only change when you change the project.</li>
          <li>A project's own item has an <b>Add to library</b> button, so other projects can use it too. Items linked to the library show a <b>Library</b> tag.</li>
          <li><b>Add from library…</b> also has <b>Canonical objects</b> and <b>Canonical fields</b>: their approved version is copied in and stays
            linked to it, so the project can move to a newer approved version later, or unlink the copy and change it freely.</li>
          <li>Here, each item says which projects use it. {used} library item{used === 1 ? ' is' : 's are'} used by at least one project.</li>
        </Box>
      </Card>
      {l.note && <Alert severity="info">{l.note}</Alert>}
    </Box>
  )
}
