import { beforeEach, describe, expect, it, vi } from 'vitest'
import { screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { Route, Routes } from 'react-router'
import { lineageApi, type Dashboard, type ImpactReport, type Lineage } from '../api/lineage'
import { IntelLayout } from '../pages/intel/IntelLayout'
import { DashboardPage, ImpactPage, LineagePage } from '../pages/intel/LineagePages'
import { renderWithProviders } from './render'

const area = (path: string) => renderWithProviders(
  <Routes>
    <Route path="/intel" element={<IntelLayout />}>
      <Route index element={<DashboardPage />} />
      <Route path="lineage/objects" element={<LineagePage mode="objects" />} />
      <Route path="impact" element={<ImpactPage />} />
    </Route>
  </Routes>, [], path)

const LINEAGE: Lineage = {
  start: 'CANONICAL_OBJECT:c1',
  nodes: [
    { key: 'REPOSITORY:r1', type: 'REPOSITORY', id: 'r1', name: 'customer-service', detail: 'branch main', status: null, projectId: null, repositoryId: 'r1', removed: false, facts: [] },
    { key: 'DISCOVERED_OBJECT:d1', type: 'DISCOVERED_OBJECT', id: 'd1', name: 'CustomerDetails', detail: 'class · JAVA', status: null, projectId: null, repositoryId: 'r1', removed: false, facts: [] },
    { key: 'DISCOVERED_OBJECT:d2', type: 'DISCOVERED_OBJECT', id: 'd2', name: 'CustomerProfile', detail: 'schema · OPENAPI', status: null, projectId: null, repositoryId: 'r2', removed: false, facts: [] },
    { key: 'CANONICAL_OBJECT:c1', type: 'CANONICAL_OBJECT', id: 'c1', name: 'Customer', detail: null, status: 'v1 approved', projectId: null, repositoryId: null, removed: false,
      facts: ['v1 approved by checker on 2026-12-15: agreed'] },
    { key: 'ENDPOINT:e1', type: 'ENDPOINT', id: 'e1', name: 'getCustomer', detail: 'GET /customers/{id} · Orders', status: null, projectId: 'p1', repositoryId: null, removed: false, facts: [] },
  ],
  edges: [
    { from: 'REPOSITORY:r1', to: 'DISCOVERED_OBJECT:d1', relation: 'contains', basis: 'SCANNED', detail: null },
    { from: 'DISCOVERED_OBJECT:d1', to: 'CANONICAL_OBJECT:c1', relation: 'mapped to', basis: 'APPROVED', detail: 'equivalent, approved by checker on 2026-12-15' },
    { from: 'DISCOVERED_OBJECT:d2', to: 'CANONICAL_OBJECT:c1', relation: 'mapped to', basis: 'PROPOSED', detail: 'partial, proposed by maker, not yet reviewed' },
    { from: 'CANONICAL_OBJECT:c1', to: 'ENDPOINT:e1', relation: 'used by', basis: 'RECORDED', detail: 'response 200 (response)' },
  ],
  truncated: false,
  counts: { REPOSITORY: 1, DISCOVERED_OBJECT: 2, CANONICAL_OBJECT: 1, ENDPOINT: 1 },
  notes: ['1 link(s) are proposed mappings: inferred by analysis, not yet approved by a reviewer.'],
}

describe('Lineage, impact and the dashboard', () => {
  beforeEach(() => vi.restoreAllMocks())

  it('shows lineage by column and how the selected item is linked, telling proposed from approved', async () => {
    const user = userEvent.setup()
    const get = vi.spyOn(lineageApi, 'lineage').mockResolvedValue(LINEAGE)
    area('/intel/lineage/objects?type=CANONICAL_OBJECT&id=c1')
    const columns = await screen.findByRole('list', { name: 'Lineage' })
    expect(get).toHaveBeenCalledWith('CANONICAL_OBJECT', 'c1')
    expect(within(columns).getByRole('listitem', { name: 'Discovered object' })).toHaveTextContent('CustomerProfile')
    const links = screen.getByRole('table', { name: 'Links of the selected item' })
    expect(within(links).getByText('Proposed (inferred, not reviewed)')).toBeInTheDocument()
    expect(within(links).getAllByText('Approved').length).toBeGreaterThan(0)
    expect(screen.getByText('v1 approved by checker on 2026-12-15: agreed')).toBeInTheDocument()

    // Only confirmed links: the proposed one goes.
    await user.click(screen.getByRole('button', { name: 'Confirmed links only' }))
    expect(within(screen.getByRole('table', { name: 'Links of the selected item' })).queryByText('Proposed (inferred, not reviewed)')).toBeNull()

    // Select another item and trace from it.
    await user.click(screen.getByRole('button', { name: 'Discovered object CustomerDetails' }))
    expect(screen.getByRole('region', { name: 'Selected item' })).toHaveTextContent('CustomerDetails')
    await user.click(screen.getByRole('button', { name: 'Trace from here' }))
    expect(get).toHaveBeenLastCalledWith('DISCOVERED_OBJECT', 'd1')
  })

  it('shows a canonical field\'s copies in project field inventories, and says lineage stops there', async () => {
    const lineage: Lineage = {
      start: 'CANONICAL_FIELD:f1',
      nodes: [
        { key: 'CANONICAL_FIELD:f1', type: 'CANONICAL_FIELD', id: 'f1', name: 'iban', detail: null, status: 'v2 approved', projectId: null, repositoryId: null, removed: false, facts: [] },
        { key: 'PROJECT_FIELD:d1', type: 'PROJECT_FIELD', id: 'd1', name: 'iban', detail: 'field inventory of Payments', status: null, projectId: 'p1', repositoryId: null, removed: false, facts: [] },
      ],
      edges: [{ from: 'CANONICAL_FIELD:f1', to: 'PROJECT_FIELD:d1', relation: 'copied into', basis: 'RECORDED', detail: 'v1, changed in the project since it was copied' }],
      truncated: false,
      counts: { CANONICAL_FIELD: 1, PROJECT_FIELD: 1 },
      notes: ['A project\'s field inventory entry is copied into its objects by value, and which objects took it isn\'t recorded, so lineage stops at the entry rather than guessing from field names.'],
    }
    const user = userEvent.setup()
    vi.spyOn(lineageApi, 'lineage').mockResolvedValue(lineage)
    area('/intel/lineage/objects?type=CANONICAL_FIELD&id=f1')
    const columns = await screen.findByRole('list', { name: 'Lineage' })
    expect(within(columns).getByRole('listitem', { name: 'Project field inventory' })).toHaveTextContent('field inventory of Payments')
    expect(screen.getByText(/lineage stops at the entry rather than guessing/)).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Project field inventory iban' }))
    expect(screen.getByRole('region', { name: 'Selected item' })).toHaveTextContent('v1, changed in the project since it was copied')
    // It opens the project's field inventory, and lineage can be traced from it (back to the canonical field).
    expect(within(screen.getByRole('region', { name: 'Selected item' })).getByRole('button', { name: 'Open' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Trace from here' })).toBeInTheDocument()
  })

  it('reports impact per endpoint, in its direction', async () => {
    const report: ImpactReport = {
      subject: { kind: 'CANONICAL_FIELD', id: 'v2', name: 'customerName', description: 'customerName v1 → v2' },
      overall: 'BREAKING', asRequest: 'BREAKING', asResponse: 'COMPATIBLE',
      changes: [{ property: 'customerName', aspect: 'maxLength', before: '140', after: '100', request: 'BREAKING', response: 'COMPATIBLE',
        reason: 'maxLength 140 → 100: fewer values are accepted' }],
      comparisons: [],
      repositories: [{ kind: 'REPOSITORY', id: 'r1', name: 'customer-service', detail: null, projectId: null, repositoryId: 'r1', level: null, why: 'has fields mapped' }],
      objects: [], fields: [],
      specifications: [{ projectId: 'p1', projectName: 'Orders', workingCopy: false, level: 'BREAKING', endpoints: 2, objects: ['Customer'] }],
      endpoints: [
        { endpointId: 'e1', name: 'createCustomer', route: 'POST /customers', projectId: 'p1', projectName: 'Orders', workingCopy: false, direction: 'REQUEST',
          place: 'request body', via: null, level: 'BREAKING', reasons: ['customerName: fewer values are accepted'] },
        { endpointId: 'e2', name: 'getCustomer', route: 'GET /customers/{id}', projectId: 'p1', projectName: 'Orders', workingCopy: false, direction: 'RESPONSE',
          place: 'response 200', via: null, level: 'COMPATIBLE', reasons: [] },
      ],
      notes: ['v2 isn\'t approved: this is what approving it would mean.'],
    }
    vi.spyOn(lineageApi, 'canonicalVersion').mockResolvedValue(report)
    area('/intel/impact?kind=version&id=v2')
    const verdict = await screen.findByRole('region', { name: 'Verdict' })
    expect(within(verdict).getByText('Overall: Breaking')).toBeInTheDocument()
    expect(within(verdict).getByText('As response: Compatible')).toBeInTheDocument()
    const endpoints = screen.getByRole('table', { name: 'Endpoints' })
    const rows = within(endpoints).getAllByRole('row')
    expect(rows[1]).toHaveTextContent('createCustomer')
    expect(rows[1]).toHaveTextContent('Request · request body')
    expect(rows[1]).toHaveTextContent('Breaking')
    expect(rows[2]).toHaveTextContent('Compatible')
    expect(screen.getByRole('table', { name: 'Changes' })).toHaveTextContent('140 → 100')
  })

  it('shows the dashboard figures it is given', async () => {
    const dash: Dashboard = {
      at: '2026-12-16T10:00:00Z',
      repositories: { repositories: 3, scans: 7, succeeded: 5, partial: 1, failed: 1, running: 0, objects: 42, fields: 400, relationships: 30,
        technologies: [{ key: 'JAVA', count: 30 }], files: [{ key: 'EXTRACTED', count: 20 }],
        recent: [{ id: 's1', repositoryId: 'r1', repositoryName: 'customer-service', status: 'SUCCEEDED', requestedAt: '2026-12-16T09:00:00Z',
          finishedAt: '2026-12-16T09:01:00Z', objectsFound: 20, fieldsFound: 200, changes: 4 }] },
      standardization: { domains: 2, canonicalFields: 12, approvedFields: 10, canonicalObjects: 4, approvedObjects: 3, fieldDuplicates: 6, objectDuplicates: 2,
        openFieldCandidates: 5, openObjectCandidates: 1, submittedVersions: 2, proposedMappings: 3, pendingReviews: 11, mappedFieldsApproved: 100,
        mappedFieldsProposed: 20, mappedObjectsApproved: 4, mappedObjectsProposed: 1,
        coverage: [{ id: 'r1', name: 'customer-service', lastScanStatus: 'SUCCEEDED', lastScanDate: null, objects: 20, fields: 200, fieldsApproved: 50, fieldsProposed: 10 }] },
      reuse: { reusedObjects: 2, specifications: 1, totalSpecifications: 4, unusedCount: 1, mostReused: [{ id: 'c1', name: 'Customer', projects: 1, copies: 1 }],
        unused: [{ id: 'c2', name: 'Branch' }] },
    }
    vi.spyOn(lineageApi, 'dashboard').mockResolvedValue(dash)
    area('/intel')
    expect(await screen.findByRole('group', { name: 'Discovered fields' })).toHaveTextContent('400')
    expect(screen.getByRole('group', { name: 'Failed scans' })).toHaveTextContent('1')
    expect(screen.getByRole('group', { name: 'Pending reviews' })).toHaveTextContent('11')
    expect(screen.getByRole('group', { name: 'Field coverage' })).toHaveTextContent('25%')
    expect(screen.getByRole('table', { name: 'Coverage by repository' })).toHaveTextContent('25% (+5% proposed)')
    expect(screen.getByRole('table', { name: 'Most reused canonical objects' })).toHaveTextContent('Customer')
    expect(screen.getByText('Branch')).toBeInTheDocument()
  })
})
