import { Fragment, useMemo, useState } from 'react'
import { Outlet, useLocation, useNavigate, useParams } from 'react-router'
import {
  AppBar, Box, Button, Divider, IconButton, ListItemIcon, ListItemText, ListSubheader, Menu, MenuItem, Switch, Toolbar, Tooltip, Typography,
} from '@mui/material'
import AddIcon from '@mui/icons-material/Add'
import ArrowDropDownIcon from '@mui/icons-material/ArrowDropDown'
import CheckIcon from '@mui/icons-material/Check'
import HelpOutlineIcon from '@mui/icons-material/HelpOutlineOutlined'
import MenuBookOutlinedIcon from '@mui/icons-material/MenuBookOutlined'
import TipsAndUpdatesOutlinedIcon from '@mui/icons-material/TipsAndUpdatesOutlined'
import LightModeOutlinedIcon from '@mui/icons-material/LightModeOutlined'
import DarkModeOutlinedIcon from '@mui/icons-material/DarkModeOutlined'
import SettingsBrightnessOutlinedIcon from '@mui/icons-material/SettingsBrightnessOutlined'
import { FieldHelpLayer } from './help/FieldHelpLayer'
import { DuplicateDialogHost } from './DuplicateDialogHost'
import { setFieldHelpOn, useFieldHelpOn } from './help/fieldHelpStore'
import { setColorMode, useColorModeChoice, type ColorModeChoice } from '../lib/colorMode'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { api } from '../api/client'
import { PreviewContext } from '../lib/preview'
import { keys, useLibrary, useProjects } from '../api/hooks'
import { ProjectDialog } from './ProjectDialog'
import { ImportDialog } from './ImportDialog'
import { ChangesButton, UserMenu } from './UserMenu'
import { useAccess } from '../lib/access'
import { type NavGroup, type SectionId, sectionOf, sections, visible } from '../lib/navigation'

/**
 * The frame of every page. The top bar has four areas, each a short menu: Design (projects), Discover (repositories),
 * Shared Library (the library and the canonical definitions) and Insights; then changes, help and the account.
 */
export function AppShell() {
  const { projectId } = useParams()
  const navigate = useNavigate()
  const { pathname } = useLocation()
  const projects = useProjects()
  const library = useLibrary()
  const client = useQueryClient()
  const access = useAccess()
  const [creating, setCreating] = useState(false)
  const [importing, setImporting] = useState(false)
  const [open, setOpen] = useState<{ id: SectionId; anchor: HTMLElement } | null>(null)
  // A working copy isn't in the project list: show it in the Design menu while it is open.
  const current = useQuery({ queryKey: keys.project(projectId ?? ''), queryFn: () => api.project(projectId!), enabled: !!projectId })
  const workingCopy = current.data?.draft ? current.data : null
  const libraryId = library.data?.projectId
  const all = useMemo(() => sections(libraryId), [libraryId])
  const active = sectionOf(pathname, libraryId)

  const [previewOpen, setPreviewOpenState] = useState(() => localStorage.getItem('preview-open') !== 'false')
  const preview = useMemo(() => ({
    open: previewOpen,
    setOpen: (o: boolean) => { setPreviewOpenState(o); localStorage.setItem('preview-open', String(o)) },
  }), [previewOpen])

  const go = (to: string) => { setOpen(null); navigate(to) }
  const addSample = async () => {
    setOpen(null)
    const project = await api.createSampleProject()
    await client.invalidateQueries({ queryKey: keys.projects })
    navigate(`/projects/${project.id}`)
  }

  const groupItems = (groups: NavGroup[]) => groups.map((g, i) => (
    <Fragment key={g.group}>
      {i > 0 && <Divider />}
      <ListSubheader sx={{ lineHeight: '30px' }}>{g.group}</ListSubheader>
      {g.items.map((item) => (
        <MenuItem key={item.to} onClick={() => go(item.to)} selected={pathname === item.to} sx={{ pl: 3 }}>
          <ListItemText primary={item.label} secondary={item.hint} slotProps={{ secondary: { sx: { fontSize: 12 } } }} />
        </MenuItem>
      ))}
    </Fragment>
  ))

  const designItems = () => {
    const list = projects.data ?? []
    return [
      <ListSubheader key="h" sx={{ lineHeight: '30px' }}>Projects</ListSubheader>,
      ...(workingCopy ? [
        <MenuItem key={workingCopy.id} onClick={() => go(`/projects/${workingCopy.id}`)} selected={projectId === workingCopy.id} sx={{ pl: 3 }}>
          <ListItemIcon>{projectId === workingCopy.id && <CheckIcon fontSize="small" />}</ListItemIcon>
          <ListItemText primary={`${workingCopy.name} (working copy)`} />
        </MenuItem>,
      ] : []),
      ...list.map((p) => (
        <MenuItem key={p.id} onClick={() => go(`/projects/${p.id}`)} selected={projectId === p.id} sx={{ pl: 3 }}>
          <ListItemIcon>{projectId === p.id && <CheckIcon fontSize="small" />}</ListItemIcon>
          <ListItemText primary={p.name} />
        </MenuItem>
      )),
      ...(list.length === 0 ? [<MenuItem key="none" disabled sx={{ pl: 3 }}>No projects yet</MenuItem>] : []),
      <Divider key="d1" />,
      ...groupItems(visible(all[0], access.can)),
      ...(access.can('PROJECT_CREATE') ? [
        <Divider key="d2" />,
        <ListSubheader key="n" sx={{ lineHeight: '30px' }}>
          New project{access.needsApproval ? ' (goes live once a checker approves it)' : ''}
        </ListSubheader>,
        <MenuItem key="empty" onClick={() => { setOpen(null); setCreating(true) }} sx={{ pl: 3 }}>
          <ListItemIcon><AddIcon fontSize="small" /></ListItemIcon>Empty project…
        </MenuItem>,
        <MenuItem key="sample" onClick={addSample} sx={{ pl: 3 }}>
          <ListItemIcon /><ListItemText primary="Copy of the Order Service sample" />
        </MenuItem>,
        <MenuItem key="import" onClick={() => { setOpen(null); setImporting(true) }} sx={{ pl: 3 }}>
          <ListItemIcon /><ListItemText primary="Import from files…" />
        </MenuItem>,
      ] : []),
    ]
  }

  return (
    <Box sx={{ display: 'flex', flexDirection: 'column', height: '100vh' }}>
      <AppBar position="static" elevation={0}>
        <Toolbar variant="dense" sx={{ gap: 0.5 }}>
          <Typography variant="h6" component="a" href="/" onClick={(e: React.MouseEvent) => { e.preventDefault(); navigate('/') }}
            sx={{ fontSize: 17, fontWeight: 600, whiteSpace: 'nowrap', color: 'inherit', textDecoration: 'none', cursor: 'pointer', mr: 2 }}>
            Spec<Box component="span" sx={{ color: 'secondary.main' }}>Forge</Box>
          </Typography>
          <Box component="nav" aria-label="Main" sx={{ display: 'flex', gap: 0.5 }}>
            {all.map((s) => {
              const groups = visible(s, access.can)
              if (s.id !== 'design' && groups.length === 0) return null
              return (
                <Tooltip key={s.id} title={s.hint} describeChild>
                  <Button color="inherit" endIcon={<ArrowDropDownIcon />} aria-haspopup="menu" aria-expanded={open?.id === s.id}
                    aria-current={active === s.id ? 'true' : undefined}
                    onClick={(e) => setOpen({ id: s.id, anchor: e.currentTarget })}
                    sx={{ textTransform: 'none', borderRadius: 1, borderBottom: 2, borderBottomLeftRadius: 0, borderBottomRightRadius: 0,
                      borderColor: active === s.id ? 'secondary.main' : 'transparent', fontWeight: active === s.id ? 600 : 400 }}>
                    {s.label}
                  </Button>
                </Tooltip>
              )
            })}
          </Box>
          <Box sx={{ flex: 1 }} />
          <ChangesButton />
          <HelpMenu />
          <UserMenu />
        </Toolbar>
      </AppBar>
      {all.map((s) => (
        <Menu key={s.id} anchorEl={open?.id === s.id ? open.anchor : null} open={open?.id === s.id} onClose={() => setOpen(null)}
          slotProps={{ paper: { sx: { minWidth: 280, maxHeight: '75vh' } }, list: { 'aria-label': s.label, dense: true } }}>
          {s.id === 'design' ? designItems() : groupItems(visible(s, access.can))}
        </Menu>
      ))}
      <Box sx={{ flex: 1, minHeight: 0, display: 'flex' }}>
        <PreviewContext.Provider value={preview}>
          <Outlet />
          <FieldHelpLayer />
          <DuplicateDialogHost />
        </PreviewContext.Provider>
      </Box>
      <ImportDialog open={importing} onClose={() => setImporting(false)} onImported={(id) => navigate(`/projects/${id}`)} />
      <ProjectDialog open={creating} onClose={() => setCreating(false)} onCreated={(p) => navigate(`/projects/${p.id}`)} />
    </Box>
  )
}

const COLOR_MODES: [ColorModeChoice, string, typeof LightModeOutlinedIcon][] = [
  ['light', 'Light (Linen & Leaf)', LightModeOutlinedIcon],
  ['dark', 'Dark', DarkModeOutlinedIcon],
  ['system', 'Match this computer', SettingsBrightnessOutlinedIcon],
]

/** Help: the user guide, the field tips (help shown when you hover over or tab into a field), and light or dark colours. */
function HelpMenu() {
  const on = useFieldHelpOn()
  const colorMode = useColorModeChoice()
  const [anchor, setAnchor] = useState<HTMLElement | null>(null)
  return (
    <>
      <Tooltip title="Help: the user guide and field tips">
        <IconButton color="inherit" aria-label="Help" aria-haspopup="menu" onClick={(e) => setAnchor(e.currentTarget)}>
          <HelpOutlineIcon />
        </IconButton>
      </Tooltip>
      <Menu anchorEl={anchor} open={!!anchor} onClose={() => setAnchor(null)} slotProps={{ list: { 'aria-label': 'Help' } }}>
        <MenuItem component="a" href="/guide" target="_blank" rel="noreferrer" onClick={() => setAnchor(null)}>
          <ListItemIcon><MenuBookOutlinedIcon fontSize="small" /></ListItemIcon>
          <ListItemText primary="User guide" secondary="Opens in a new tab" />
        </MenuItem>
        <MenuItem onClick={() => setFieldHelpOn(!on)} role="menuitemcheckbox" aria-checked={on}>
          <ListItemIcon><TipsAndUpdatesOutlinedIcon fontSize="small" /></ListItemIcon>
          <ListItemText primary="Field tips" secondary={on ? 'On: hover over any field to see what it is for' : 'Off'} />
          <Switch edge="end" size="small" checked={on} tabIndex={-1} slotProps={{ input: { 'aria-hidden': true } }} />
        </MenuItem>
        <Divider />
        <ListSubheader sx={{ lineHeight: '32px' }}>Colours</ListSubheader>
        {COLOR_MODES.map(([value, label, Icon]) => (
          <MenuItem key={value} role="menuitemradio" aria-checked={colorMode === value} selected={colorMode === value}
            onClick={() => setColorMode(value)}>
            <ListItemIcon><Icon fontSize="small" /></ListItemIcon>
            <ListItemText primary={label} />
            {colorMode === value && <CheckIcon fontSize="small" sx={{ ml: 2 }} />}
          </MenuItem>
        ))}
      </Menu>
    </>
  )
}
