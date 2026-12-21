import { NavLink, Outlet, useLocation } from 'react-router'
import { Alert, Box, List, ListItemButton, ListItemText, ListSubheader, Typography } from '@mui/material'
import { useAccess } from '../../lib/access'
import { useLibrary } from '../../api/hooks'
import { sectionOf, sections, visible } from '../../lib/navigation'

/**
 * The frame of the Discover, Shared Library and Insights pages: the area's navigation on the left, the page on the
 * right. Discover and the lineage pages show repository content, so they need permission to view repository
 * intelligence; the canonical definitions don't.
 */
export function IntelLayout() {
  const access = useAccess()
  const { pathname } = useLocation()
  const library = useLibrary()
  const id = sectionOf(pathname, library.data?.projectId) ?? 'discover'
  const section = sections(library.data?.projectId).find((s) => s.id === id)!
  const open = id === 'library' || id === 'design'
  if (!open && !access.can('INTEL_VIEW')) {
    return <Box sx={{ p: 3 }}><Alert severity="info">Your role doesn't include repository intelligence.</Alert></Box>
  }
  return (
    <Box sx={{ display: 'flex', flex: 1, minHeight: 0 }}>
      <Box component="nav" aria-label={section.label} sx={{ width: 230, flexShrink: 0, borderRight: 1, borderColor: 'divider',
        bgcolor: 'background.paper', overflow: 'auto', display: { xs: 'none', md: 'block' } }}>
        {visible(section, access.can).map((g) => (
          <List key={g.group} dense subheader={<ListSubheader sx={{ lineHeight: '32px', mt: 1 }}>{g.group}</ListSubheader>}>
            {g.items.map((i) => (
              <ListItemButton key={i.to} component={NavLink} to={i.to} end={i.to === '/intel' || /^\/projects\/[^/]+$/.test(i.to)}
                sx={{ pl: 3, '&.active': { bgcolor: 'action.selected', fontWeight: 600 } }}>
                <ListItemText primary={i.label} />
              </ListItemButton>
            ))}
          </List>
        ))}
      </Box>
      <Box sx={{ flex: 1, minWidth: 0, overflow: 'auto' }}>
        <Outlet />
      </Box>
    </Box>
  )
}

/** A page's title row, as elsewhere in SpecForge. */
export function IntelHeader({ title, subtitle, actions }: { title: string; subtitle?: string; actions?: React.ReactNode }) {
  return (
    <Box sx={{ px: 3, py: 1.5, borderBottom: 1, borderColor: 'divider', bgcolor: 'background.paper', display: 'flex', alignItems: 'center',
      gap: 2, flexWrap: 'wrap' }}>
      <Box sx={{ flex: 1, minWidth: 260 }}>
        <Typography variant="h6" component="h1">{title}</Typography>
        {subtitle && <Typography variant="body2" color="text.secondary">{subtitle}</Typography>}
      </Box>
      {actions}
    </Box>
  )
}
