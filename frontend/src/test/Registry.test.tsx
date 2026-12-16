import { beforeEach, describe, expect, it, vi } from 'vitest'
import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { Route, Routes } from 'react-router'
import { registry, type Detail, type Summary, type VersionView } from '../api/registry'
import { api } from '../api/client'
import { IntelLayout } from '../pages/intel/IntelLayout'
import {
  ApprovalQueuePage, CanonicalSelectorPage, RegistryDetailPage, RegistryListPage,
} from '../pages/intel/RegistryPages'
import { renderWithProviders } from './render'

const summary = (over: Partial<Summary> = {}): Summary => ({
  id: 'c1', kind: 'OBJECT', name: 'Customer', domainId: 'd1', domainName: 'customer', status: 'ACTIVE', currentVersion: 1, openVersion: 2,
  openStatus: 'SUBMITTED', type: 'object', description: 'A retail customer', fields: 2, mappings: 1, uses: 0, updatedBy: 'maker',
  updatedAt: '2026-12-15T10:00:00Z', ...over,
})

const version = (over: Partial<VersionView> = {}): VersionView => ({
  id: 'v1', kind: 'OBJECT', subjectId: 'c1', name: 'Customer', version: 1, status: 'APPROVED', definition: { description: 'A retail customer', example: null },
  members: [{ canonicalFieldId: 'f1', fieldName: 'customerId', propertyName: 'customerId', required: true, description: null, fieldVersion: 1,
    fieldCurrentVersion: 2, fieldStatus: 'ACTIVE', definition: { type: 'STRING', maxLength: 12 }, newerAvailable: true }],
  relationships: [{ targetObjectId: 'o2', targetName: 'Address', targetVersion: 1, targetCurrentVersion: 1, type: 'COMPOSES', propertyName: 'homeAddress',
    cardinality: '0..1', required: false, description: null, newerAvailable: false }],
  changeNote: null, createdBy: 'maker', createdAt: '2026-12-14T10:00:00Z', updatedAt: '2026-12-14T10:00:00Z', submittedBy: 'maker',
  submittedAt: '2026-12-14T10:00:00Z', decidedBy: 'checker', decidedAt: '2026-12-14T11:00:00Z', decisionComment: null, canEdit: false, canApprove: false,
  approveBlockedBy: null, ...over,
})

const DETAIL: Detail = {
  summary: summary(),
  current: version(),
  open: version({ id: 'v2', version: 2, status: 'SUBMITTED', canApprove: true, approveBlockedBy: 'approve field segment first: an approved object only refers to approved definitions',
    changeNote: 'adds the segment', decidedBy: null, decidedAt: null }),
  versions: [], mappings: [], mappingsHidden: false, usedIn: [], projects: [],
}

const area = (path: string) => renderWithProviders(
  <Routes>
    <Route path="/intel" element={<IntelLayout />}>
      <Route path="registry/fields" element={<RegistryListPage kind="FIELD" />} />
      <Route path="registry/objects/:id" element={<RegistryDetailPage kind="OBJECT" />} />
      <Route path="approvals" element={<ApprovalQueuePage />} />
      <Route path="selector" element={<CanonicalSelectorPage />} />
    </Route>
  </Routes>, [], path)

describe('Canonical registry', () => {
  beforeEach(() => {
    vi.restoreAllMocks()
    vi.spyOn(registry, 'domains').mockResolvedValue([{ id: 'd1', name: 'customer', description: null, owner: null, fields: 1, objects: 1,
      createdBy: 'admin', createdAt: '2026-12-15T10:00:00Z', updatedBy: 'admin', updatedAt: '2026-12-15T10:00:00Z' }])
  })

  it('lists canonical fields and creates a draft', async () => {
    const user = userEvent.setup()
    vi.spyOn(registry, 'list').mockResolvedValue([summary({ id: 'f1', kind: 'FIELD', name: 'customerId', type: 'string', openVersion: null, openStatus: null })])
    const create = vi.spyOn(registry, 'createField').mockResolvedValue({ ...DETAIL, summary: summary({ id: 'f9', kind: 'FIELD', name: 'segment' }) })
    area('/intel/registry/fields')
    const table = await screen.findByRole('table', { name: 'Canonical fields' })
    expect(await within(table).findByText('customerId')).toBeInTheDocument()
    expect(within(table).getByText('v1 · Approved')).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'New canonical field' }))
    await user.type(screen.getByLabelText('Name'), 'segment')
    await user.type(screen.getByLabelText('Max length'), '20')
    await user.click(screen.getByRole('button', { name: 'Create draft' }))
    await waitFor(() => expect(create).toHaveBeenCalledWith(expect.objectContaining({
      name: 'segment', definition: expect.objectContaining({ type: 'STRING', maxLength: 20 }),
    })))
  })

  it('shows the approved version beside the next, and says why it cannot be approved yet', async () => {
    vi.spyOn(registry, 'detail').mockResolvedValue(DETAIL)
    area('/intel/registry/objects/c1')
    expect(await screen.findByText(/Can't be approved yet: approve field segment first/)).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Approve' })).toBeDisabled()
    expect(screen.getByRole('button', { name: 'Reject' })).toBeEnabled()
    const approved = screen.getByRole('table', { name: 'Customer v1 fields' })
    expect(within(approved).getByText('homeAddress')).toBeInTheDocument()
    expect(within(approved).getByText('newer')).toBeInTheDocument()
    expect(screen.getByText('Change: adds the segment')).toBeInTheDocument()
  })

  it('approves from the queue, showing what changed', async () => {
    const user = userEvent.setup()
    vi.spyOn(registry, 'queue').mockResolvedValue({ versions: [{ id: 'v2', kind: 'FIELD', subjectId: 'f1', name: 'customerId', domainName: 'customer',
      version: 2, status: 'SUBMITTED', changeNote: 'CIF grows to 20', createdBy: 'maker', createdAt: '2026-12-15T10:00:00Z', submittedBy: 'maker',
      submittedAt: '2026-12-15T10:00:00Z', decidedBy: null, decidedAt: null, proposedMappings: 2 }], mappings: [] })
    vi.spyOn(registry, 'version').mockResolvedValue(version({ id: 'v2', kind: 'FIELD', status: 'SUBMITTED', canApprove: true }))
    vi.spyOn(registry, 'diff').mockResolvedValue({ kind: 'FIELD', name: 'customerId', fromVersion: 1, toVersion: 2, changes: ['maxLength: 12 → 20'] })
    const approve = vi.spyOn(registry, 'approve').mockResolvedValue(version())
    area('/intel/approvals')
    const item = await screen.findByRole('region', { name: 'customerId v2' })
    expect(await within(item).findByText('maxLength: 12 → 20')).toBeInTheDocument()
    expect(within(item).getByText(/2 mapping\(s\) approved with it/)).toBeInTheDocument()
    await user.click(within(item).getByRole('button', { name: 'Approve' }))
    expect(approve).toHaveBeenCalledWith('v2', '')
  })

  it('uses a canonical object in the working copy of a project with a change open', async () => {
    const user = userEvent.setup()
    vi.spyOn(api, 'projects').mockResolvedValue([{ id: 'p1', name: 'Orders', draft: false, openChange: { id: 'ch1', kind: 'UPDATE', status: 'OPEN',
      maker: 'me', title: null, draftId: 'p1-draft', projectId: 'p1', libraryDraft: false } } as never])
    vi.spyOn(registry, 'list').mockResolvedValue([summary({ openVersion: null, openStatus: null })])
    vi.spyOn(registry, 'references').mockResolvedValue([])
    vi.spyOn(registry, 'openApi').mockResolvedValue({ yaml: 'components: {}', schemas: ['Customer', 'Address'] })
    const use = vi.spyOn(registry, 'use').mockResolvedValue({ created: ['Customer', 'Address'], updated: [], kept: [], references: [] })
    area('/intel/selector?projectId=p1')
    const table = await screen.findByRole('table', { name: 'Approved canonical objects' })
    await user.click(await within(table).findByRole('button', { name: 'Customer' }))
    expect(await screen.findByText('Brings Customer, Address')).toBeInTheDocument()
    await user.click(within(table).getByRole('button', { name: 'Use in project' }))
    expect(use).toHaveBeenCalledWith('p1-draft', 'c1')
    expect(await screen.findByText(/Added Customer, Address/)).toBeInTheDocument()
  })
})
