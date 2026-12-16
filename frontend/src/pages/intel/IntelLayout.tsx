import { NavLink, Outlet } from 'react-router'
import { Alert, Box, List, ListItemButton, ListItemText, ListSubheader, Typography } from '@mui/material'
import { useAccess } from '../../lib/access'

/** The sections of repository intelligence and standardization. Each shows once it is built. */
export const INTEL_NAV: { group: string; items: { label: string; path: string }[] }[] = [
  { group: 'Overview', items: [{ label: 'Dashboard', path: '/intel' }] },
  {
    group: 'Repository intelligence', items: [
      { label: 'Repositories', path: 'repositories' },
      { label: 'Scan history', path: 'scans' },
      { label: 'Discovered objects', path: 'objects' },
      { label: 'Discovered fields', path: 'fields' },
    ],
  },
  {
    group: 'Semantic analysis', items: [
      { label: 'Field similarity', path: 'analysis/fields' },
      { label: 'Object similarity', path: 'analysis/objects' },
      { label: 'Duplicate candidates', path: 'analysis/duplicates' },
    ],
  },
  {
    group: 'Standardization', items: [
      { label: 'Review workbench', path: 'workbench' },
      { label: 'Approval queue', path: 'approvals' },
    ],
  },
  {
    group: 'Canonical registry', items: [
      { label: 'Business domains', path: 'registry/domains' },
      { label: 'Canonical fields', path: 'registry/fields' },
      { label: 'Canonical objects', path: 'registry/objects' },
      { label: 'Versions', path: 'registry/versions' },
    ],
  },
  {
    group: 'Specification designer', items: [
      { label: 'API specifications', path: '/' },
      { label: 'Canonical object selector', path: 'selector' },
    ],
  },
  {
    group: 'Lineage', items: [
      { label: 'Object lineage', path: 'lineage/objects' },
      { label: 'Field lineage', path: 'lineage/fields' },
      { label: 'Impact analysis', path: 'impact' },
    ],
  },
]

/** The area's frame: navigation on the left, the page on the right. */
export function IntelLayout() {
  const access = useAccess()
  if (!access.can('INTEL_VIEW')) {
    return <Box sx={{ p: 3 }}><Alert severity="info">Your role doesn't include repository intelligence.</Alert></Box>
  }
  return (
    <Box sx={{ display: 'flex', flex: 1, minHeight: 0 }}>
      <Box component="nav" aria-label="Repository intelligence" sx={{ width: 230, flexShrink: 0, borderRight: 1, borderColor: 'divider',
        bgcolor: 'background.paper', overflow: 'auto', display: { xs: 'none', md: 'block' } }}>
        {INTEL_NAV.map((g) => (
          <List key={g.group} dense subheader={<ListSubheader sx={{ lineHeight: '32px', mt: 1 }}>{g.group}</ListSubheader>}>
            {g.items.map((i) => (
              <ListItemButton key={i.path} component={NavLink} to={i.path.startsWith('/') ? i.path : `/intel/${i.path}`} end={i.path.startsWith('/')}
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
