import { describe, expect, it } from 'vitest'
import { screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { AppShell } from '../components/AppShell'
import { sectionOf } from '../lib/navigation'
import { setColorMode } from '../lib/colorMode'
import { buildTheme } from '../theme'
import type { LibraryView, Project } from '../api/types'
import { renderWithProviders } from './render'

const projects = [{ id: 'p1', name: 'Shop' }, { id: 'p2', name: 'Payments' }] as Project[]
const library: LibraryView = { projectId: 'lib', name: 'Shared library', objects: 0, fields: 0, errorCodes: 0, usage: [], note: null }
const shell = (path: string, me?: unknown) => renderWithProviders(<AppShell />, [
  [['projects'], projects], [['library'], library], ...(me ? [[['me'], me] as [readonly unknown[], unknown]] : []),
], path)

describe('Main menu', () => {
  it('has four areas, and marks the one you are in', () => {
    shell('/intel/registry/fields')
    const nav = screen.getByRole('navigation', { name: 'Main' })
    expect(within(nav).getAllByRole('button').map((b) => b.textContent)).toEqual(['Design', 'Discover', 'Shared Library', 'Insights'])
    expect(within(nav).getByRole('button', { name: 'Shared Library' })).toHaveAttribute('aria-current', 'true')
    expect(screen.queryByRole('button', { name: /Repositories|Capability map|User guide|Generate/ })).not.toBeInTheDocument()
  })

  it('lists the library\'s inventories and every canonical page under Shared Library', async () => {
    const user = userEvent.setup()
    shell('/')
    await user.click(screen.getByRole('button', { name: 'Shared Library' }))
    const menu = screen.getByRole('menu', { name: 'Shared Library' })
    const items = within(menu).getAllByRole('menuitem').map((m) => m.querySelector('.MuiListItemText-primary')?.textContent)
    expect(items).toEqual(['Library overview', 'Field inventory', 'Object inventory', 'Error codes',
      'Canonical fields', 'Canonical objects', 'Business domains', 'Versions', 'Approval queue'])
  })

  it('switches project and starts new ones from Design', async () => {
    const user = userEvent.setup()
    shell('/')
    await user.click(screen.getByRole('button', { name: 'Design' }))
    const menu = screen.getByRole('menu', { name: 'Design' })
    expect(within(menu).getByRole('menuitem', { name: 'Payments' })).toBeInTheDocument()
    expect(within(menu).getByRole('menuitem', { name: /Empty project/ })).toBeInTheDocument()
    expect(within(menu).getByRole('menuitem', { name: /Canonical object selector/ })).toBeInTheDocument()
  })

  it('puts the guide and field tips under Help', async () => {
    const user = userEvent.setup()
    shell('/')
    await user.click(screen.getByRole('button', { name: 'Help' }))
    const menu = screen.getByRole('menu', { name: 'Help' })
    expect(within(menu).getByRole('menuitem', { name: /User guide/ })).toHaveAttribute('href', '/guide')
    const tips = within(menu).getByRole('menuitemcheckbox', { name: /Field tips/ })
    const before = tips.getAttribute('aria-checked')
    await user.click(tips)
    expect(tips.getAttribute('aria-checked')).not.toBe(before)
  })

  it('chooses light or dark colours under Help, light by default, remembered in this browser', async () => {
    const user = userEvent.setup()
    setColorMode('light')
    shell('/')
    await user.click(screen.getByRole('button', { name: 'Help' }))
    const menu = screen.getByRole('menu', { name: 'Help' })
    expect(within(menu).getByRole('menuitemradio', { name: 'Light (Linen & Leaf)' })).toHaveAttribute('aria-checked', 'true')
    await user.click(within(menu).getByRole('menuitemradio', { name: 'Dark' }))
    expect(within(menu).getByRole('menuitemradio', { name: 'Dark' })).toHaveAttribute('aria-checked', 'true')
    expect(localStorage.getItem('color-mode')).toBe('dark')
    await user.click(within(menu).getByRole('menuitemradio', { name: 'Match this computer' }))
    expect(localStorage.getItem('color-mode')).toBe('system')
    setColorMode('light')
    expect(localStorage.getItem('color-mode')).toBeNull()
  })

  it('has light and dark colour schemes with readable buttons', () => {
    expect(buildTheme('light').palette.primary.main).toBe('#3a7d44')
    expect(buildTheme('dark').palette.mode).toBe('dark')
    expect(buildTheme('dark').palette.primary.contrastText).toBe('#0f1712')
  })

  it('shows Discover only to people who may view repository intelligence', () => {
    shell('/', { authEnabled: true, approval: false, signedIn: true, methods: [],
      user: { username: 'v', displayName: 'Viewer', roles: ['Viewer'], features: ['PROJECT_VIEW'], source: 'BUILTIN' } })
    const nav = screen.getByRole('navigation', { name: 'Main' })
    expect(within(nav).getAllByRole('button').map((b) => b.textContent)).toEqual(['Design', 'Shared Library', 'Insights'])
  })

  it('knows which area each page is in', () => {
    expect(sectionOf('/', 'lib')).toBe('design')
    expect(sectionOf('/projects/p1/endpoints', 'lib')).toBe('design')
    expect(sectionOf('/projects/lib/fields', 'lib')).toBe('library')
    expect(sectionOf('/intel/registry/objects/x', 'lib')).toBe('library')
    expect(sectionOf('/intel/approvals', 'lib')).toBe('library')
    expect(sectionOf('/intel/repositories', 'lib')).toBe('discover')
    expect(sectionOf('/intel/workbench/o1', 'lib')).toBe('discover')
    expect(sectionOf('/intel', 'lib')).toBe('insights')
    expect(sectionOf('/capability-map/radial', 'lib')).toBe('insights')
    expect(sectionOf('/reports', 'lib')).toBe('insights')
    expect(sectionOf('/changes', 'lib')).toBeNull()
  })
})
