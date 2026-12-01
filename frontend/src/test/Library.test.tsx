import { beforeEach, describe, expect, it, vi } from 'vitest'
import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { Route, Routes } from 'react-router'
import { FieldInventoryPage } from '../pages/FieldInventoryPage'
import { ProjectPage } from '../pages/ProjectPage'
import { api } from '../api/client'
import { fieldHelp, screenHelp } from '../lib/help'
import type { FieldDefinition, LibraryView, Project } from '../api/types'
import { renderWithProviders } from './render'

const project = { id: 'p', name: 'Shop', basePackage: 'x', version: '1', defaultImplementationStyle: 'IMPLEMENTATION_CLASS', allowCircularReferences: false, library: false } as Project
const lib = { ...project, id: 'lib', name: 'Shared library', library: true } as Project
const def = (id: string, name: string, libraryId: string | null = null): FieldDefinition =>
  ({ id, projectId: 'x', field: { name, type: 'STRING', required: false, enumValues: [] }, usedIn: [], libraryId }) as FieldDefinition
const view: LibraryView = {
  projectId: 'lib', name: 'Shared library', objects: 4, fields: 2, errorCodes: 9, note: 'Made from the projects\' inventories: 15 items.',
  usage: [{ libraryId: 'L1', projects: [{ id: 'p', name: 'Shop' }, { id: 'q', name: 'Payments' }] }],
}

const seed = (path: string, own: FieldDefinition[]) => renderWithProviders(<Routes>
  <Route path="/projects/:projectId/fields" element={<FieldInventoryPage />} />
  <Route path="/projects/:projectId" element={<ProjectPage />} />
</Routes>, [
  [['projects', 'p'], project], [['projects', 'lib'], lib], [['library'], view],
  [['projects', 'p', 'field-definitions'], own], [['projects', 'p', 'payloads'], []], [['projects', 'p', 'error-codes'], []],
  [['projects', 'lib', 'field-definitions'], [def('L1', 'currency'), def('L2', 'email')]], [['projects', 'lib', 'payloads'], []], [['projects', 'lib', 'error-codes'], []],
], path)

describe('Shared library', () => {
  beforeEach(() => vi.restoreAllMocks())

  it('copies library items into a project, saying which are already there', async () => {
    const user = userEvent.setup()
    const use = vi.spyOn(api, 'useFromLibrary').mockResolvedValue({ created: ['email'], reused: [], renamed: [] })
    seed('/projects/p/fields', [def('f1', 'currency', 'L1')])
    await user.click(screen.getByRole('button', { name: 'Add from library…' }))
    const dialog = screen.getByRole('dialog', { name: 'Add from the shared library' })
    expect(within(dialog).getByRole('tab', { name: 'Fields', selected: true })).toBeInTheDocument()
    const items = within(dialog).getByRole('list', { name: 'Library items' })
    expect(within(items).getAllByRole('button')[0]).toHaveTextContent('in this project')
    expect(within(dialog).getByRole('button', { name: 'Copy into the project' })).toBeDisabled()
    await user.click(within(dialog).getByRole('checkbox', { name: 'Choose email' }))
    await user.click(within(dialog).getByRole('button', { name: 'Copy 1 into the project' }))
    await waitFor(() => expect(use).toHaveBeenCalledWith('p', { objectIds: [], fieldIds: ['L2'], errorCodeIds: [] }))
    expect(await within(dialog).findByText(/New: email/)).toBeInTheDocument()
  })

  it('tags linked items, and adds the others to the library', async () => {
    const user = userEvent.setup()
    const add = vi.spyOn(api, 'addToLibrary').mockResolvedValue({ created: ['notes'], reused: [], renamed: [] })
    seed('/projects/p/fields', [def('f1', 'currency', 'L1'), def('f2', 'notes')])
    expect(screen.getByLabelText('currency is in the shared library')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Add currency to the library' })).not.toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Add notes to the library' }))
    await waitFor(() => expect(add).toHaveBeenCalledWith('p', { fieldIds: ['f2'] }))
    expect(await screen.findByText(/Added to the shared library: copied notes/)).toBeInTheDocument()
  })

  it('in the library itself: a note, where each item is used, and no "Add from library"', () => {
    renderWithProviders(<Routes><Route path="/projects/:projectId/fields" element={<FieldInventoryPage />} /></Routes>, [
      [['projects', 'lib'], lib], [['library'], view], [['projects', 'lib', 'field-definitions'], [def('L1', 'currency'), def('L2', 'email')]],
    ], '/projects/lib/fields')
    expect(screen.getByText(/This is the/)).toHaveTextContent('shared library')
    expect(screen.queryByRole('button', { name: 'Add from library…' })).not.toBeInTheDocument()
    expect(screen.getByText('Used in 2 projects')).toBeInTheDocument()
    expect(screen.getByText('Not used yet')).toBeInTheDocument()
  })

  it('has an overview of what it holds', () => {
    seed('/projects/lib', [])
    const cards = within(screen.getByRole('list', { name: 'Library contents' })).getAllByRole('listitem')
    expect(cards.map((c) => c.textContent)).toEqual(['4Object inventory', '2Field inventory', '9Error codes'])
    expect(screen.getByText(/15 items/)).toBeInTheDocument()
    expect(screen.getByText(/1 library item is used by at least one project/)).toBeInTheDocument()
  })

  it('explains itself', () => {
    expect(screenHelp('library')?.summary).toMatch(/every project/)
    expect(fieldHelp('Find in the library')).toBeTruthy()
    expect(fieldHelp('Choose email')).toBeTruthy()
  })
})
