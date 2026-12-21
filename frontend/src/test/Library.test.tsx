import { beforeEach, describe, expect, it, vi } from 'vitest'
import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { Route, Routes } from 'react-router'
import { FieldInventoryPage } from '../pages/FieldInventoryPage'
import { ProjectPage } from '../pages/ProjectPage'
import { api } from '../api/client'
import { registry, type Summary } from '../api/registry'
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

const canonical = (id: string, name: string, kind: 'FIELD' | 'OBJECT', currentVersion: number | null, openVersion: number | null = null): Summary => ({
  id, kind, name, domainId: null, domainName: 'Payments', status: currentVersion ? 'ACTIVE' : 'DRAFT', currentVersion, openVersion,
  openStatus: openVersion ? 'SUBMITTED' : null, type: 'string', description: null, fields: 0, mappings: 0, uses: 0, updatedBy: null, updatedAt: '',
})
const canonicalFields = [canonical('C1', 'iban', 'FIELD', 2, 3), canonical('C2', 'bic', 'FIELD', null, 1), canonical('C3', 'currencyCode', 'FIELD', 1)]
const canonicalObjects = [canonical('O1', 'Party', 'OBJECT', 1)]

const seed = (path: string, own: FieldDefinition[]) => renderWithProviders(<Routes>
  <Route path="/projects/:projectId/fields" element={<FieldInventoryPage />} />
  <Route path="/projects/:projectId" element={<ProjectPage />} />
</Routes>, [
  [['projects', 'p'], project], [['projects', 'lib'], lib], [['library'], view],
  [['projects', 'p', 'field-definitions'], own], [['projects', 'p', 'payloads'], []], [['projects', 'p', 'error-codes'], []],
  [['projects', 'lib', 'field-definitions'], [def('L1', 'currency'), def('L2', 'email')]], [['projects', 'lib', 'payloads'], []], [['projects', 'lib', 'error-codes'], []],
  [['canonical', 'FIELD', 'list', {}], canonicalFields], [['canonical', 'OBJECT', 'list', {}], canonicalObjects], [['canonical', 'references', 'p'], []],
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

  it('lists every canonical field with its status, and copies approved ones in', async () => {
    const user = userEvent.setup()
    const useFields = vi.spyOn(registry, 'useFields').mockResolvedValue({ created: ['iban (v2)'], kept: [] })
    const linked = { ...def('f1', 'currencyCode'), canonical: { fieldId: 'C3', name: 'currencyCode', version: 1, latestVersion: 1, modified: false } }
    seed('/projects/p/fields', [linked])
    await user.click(screen.getByRole('button', { name: 'Add from library…' }))
    const dialog = screen.getByRole('dialog', { name: 'Add from the shared library' })
    await user.click(within(dialog).getByRole('tab', { name: 'Canonical fields' }))
    const items = within(within(dialog).getByRole('list', { name: 'Library items' })).getAllByRole('button')
    expect(items.map((i) => i.textContent)).toEqual([
      expect.stringContaining('Approved v2 · v3 waiting for approval · Payments'),
      expect.stringContaining('No approved version yet'),
      expect.stringContaining('in this project'),
    ])
    // Not approved: can't be chosen.
    expect(within(dialog).getByRole('checkbox', { name: 'Choose bic' })).toBeDisabled()
    await user.click(within(dialog).getByRole('checkbox', { name: 'Choose iban' }))
    await user.click(within(dialog).getByRole('button', { name: 'Copy 1 into the project' }))
    await waitFor(() => expect(useFields).toHaveBeenCalledWith('p', ['C1']))
    expect(await within(dialog).findByText(/New: iban \(v2\)/)).toBeInTheDocument()
  })

  it('says why a canonical object couldn\'t be copied, and copies the rest', async () => {
    const user = userEvent.setup()
    vi.spyOn(registry, 'use').mockRejectedValue(new Error('this project already has its own object called Party'))
    const useFields = vi.spyOn(registry, 'useFields').mockResolvedValue({ created: ['iban (v2)'], kept: [] })
    seed('/projects/p/fields', [])
    await user.click(screen.getByRole('button', { name: 'Add from library…' }))
    const dialog = screen.getByRole('dialog', { name: 'Add from the shared library' })
    await user.click(within(dialog).getByRole('tab', { name: 'Canonical objects' }))
    await user.click(within(dialog).getByRole('checkbox', { name: 'Choose Party' }))
    await user.click(within(dialog).getByRole('tab', { name: /Canonical fields/ }))
    await user.click(within(dialog).getByRole('checkbox', { name: 'Choose iban' }))
    await user.click(within(dialog).getByRole('button', { name: 'Copy 2 into the project' }))
    expect(await within(dialog).findByText(/Party: this project already has its own object called Party/)).toBeInTheDocument()
    expect(within(dialog).getByText(/New: iban \(v2\)/)).toBeInTheDocument()
    expect(useFields).toHaveBeenCalled()
  })

  it('tags canonical copies, and moves them to a newer approved version', async () => {
    const user = userEvent.setup()
    const update = vi.spyOn(registry, 'updateFieldCopy').mockResolvedValue(def('f1', 'iban'))
    const copy = { ...def('f1', 'iban'), canonical: { fieldId: 'C1', name: 'iban', version: 1, latestVersion: 2, modified: true } }
    seed('/projects/p/fields', [copy])
    await user.click(screen.getByRole('button', { name: 'iban: Canonical v1 · changed · v2 available' }))
    await user.click(screen.getByRole('menuitem', { name: /Update to v2/ }))
    // Changed in the project: updating replaces those changes, which the menu said.
    await waitFor(() => expect(update).toHaveBeenCalledWith('p', 'f1', true))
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
    const canonicalCards = within(screen.getByRole('list', { name: 'Canonical definitions' })).getAllByRole('listitem')
    expect(canonicalCards.map((c) => c.textContent)).toEqual(['1Canonical objects · 1 approved', '3Canonical fields · 2 approved'])
  })

  it('explains itself', () => {
    expect(screenHelp('library')?.summary).toMatch(/every project/)
    expect(fieldHelp('Find in the library')).toBeTruthy()
    expect(fieldHelp('Choose email')).toBeTruthy()
  })
})
