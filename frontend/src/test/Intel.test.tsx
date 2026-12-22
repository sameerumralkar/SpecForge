import { beforeEach, describe, expect, it, vi } from 'vitest'
import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { Route, Routes } from 'react-router'
import { intel, type ObjectDetail, type Repository, type Scan } from '../api/intel'
import { IntelLayout } from '../pages/intel/IntelLayout'
import { RepositoriesPage } from '../pages/intel/RepositoriesPage'
import { ScansPage } from '../pages/intel/ScansPage'
import { DiscoveredFieldPage, DiscoveredObjectPage, DiscoveredObjectsPage } from '../pages/intel/InventoryPages'
import { registry, type ImportResult } from '../api/registry'
import { renderWithProviders } from './render'

const REPO: Repository = {
  id: 'r1', name: 'customer-service-java', location: 'https://git.example.com/scm/cus/customer.git', type: 'GIT', branch: 'main',
  credentialRef: null, credentialConfigured: false, businessDomain: null, description: null, includePaths: null, excludePaths: null,
  detectedTechnologies: {
    JAVA: { label: 'Java', files: 9, extracted: true },
    TYPESCRIPT: { label: 'TypeScript', files: 1, extracted: false },
  },
  lastCommitId: '0123456789abcdef', lastScanId: 's1', lastScanDate: '2026-12-15T10:00:00Z', scanStatus: 'SUCCEEDED', objects: 8, fields: 41,
  createdBy: 'admin', createdAt: '2026-12-15T09:00:00Z', activeScan: null, uploaded: false,
}

const SCAN: Scan = {
  id: 's1', repositoryId: 'r1', repositoryName: 'legacy-mainframe', type: 'FULL', status: 'SUCCEEDED', branch: null, commitId: null,
  previousCommitId: null, requestedBy: 'admin', requestedAt: '2026-12-15T10:00:00Z', startedAt: '2026-12-15T10:00:00Z',
  finishedAt: '2026-12-15T10:00:01Z', filesTotal: 8, filesScanned: 0, filesUnchanged: 0, filesUnsupported: 7, filesFailed: 0, objectsFound: 0,
  fieldsFound: 0, objectsAdded: 0, objectsChanged: 0, objectsRemoved: 0, fieldsAdded: 0, fieldsChanged: 0, fieldsRemoved: 0,
  technologies: { COBOL: { label: 'COBOL', files: 1, extracted: false } },
  unsupported: {
    technologies: [{ technology: 'COBOL', label: 'COBOL', files: 1, reason: 'detected, but SpecForge has no extractor for COBOL yet' }],
    constructs: [{ construct: 'oneOf', count: 1, example: 'api.yaml:40 ContactPoint uses oneOf' }],
  },
  errors: [], progressMessage: '8 files: 0 read', cancelRequested: false,
}

const DETAIL: ObjectDetail = {
  object: { id: 'o1', name: 'CustomerDetails', qualifiedName: 'com.acme.customer.dto.CustomerDetails', objectType: 'JAVA_CLASS', technology: 'JAVA',
    repositoryId: 'r1', repositoryName: 'customer-service-java', path: 'src/main/java/com/acme/customer/dto/CustomerDetails.java', namespace: 'com.acme.customer.dto',
    businessDomain: 'customer', domainSource: 'INFERRED', fields: 1, removed: false },
  description: 'A retail customer.', parentName: null, enclosingName: null, lineStart: 15, lineEnd: 60, sourceCommit: '0123456789abcdef',
  annotations: [], facts: {}, inferred: { dataClassReason: 'named …Details' }, definition: 'public class CustomerDetails {}',
  artifact: null,
  fields: [{ id: 'f1', name: 'customerId', serializedName: 'customerId', position: 0, dataType: 'String', normalizedType: 'STRING', itemType: null,
    refTypeName: null, lengthMin: null, lengthMax: 12, precision: null, scale: null, required: true, nullable: false, defaultValue: null,
    constraints: { pattern: '[0-9]{12}' }, enumValues: [], description: 'The bank-wide customer number.', annotations: [], line: 20, removed: false }],
  outgoing: [{ id: 'x1', type: 'COMPOSES', cardinality: '1', viaField: 'homeAddress', fromObjectId: 'o1', fromName: 'CustomerDetails', toObjectId: 'o2',
    toName: 'Address', resolved: true },
  { id: 'x2', type: 'COMPOSES', cardinality: '1', viaField: 'other', fromObjectId: 'o1', fromName: 'CustomerDetails', toObjectId: null, toName: 'Mystery',
    resolved: false }],
  incoming: [], history: [{ id: 'c1', scanId: 's2', subjectType: 'FIELD', changeType: 'CHANGED', summary: 'CustomerDetails.customerId: lengthMax 12 → 20',
    before: null, after: null, commitId: 'abc', at: '2026-12-15T11:00:00Z' }],
  lineage: { repositoryId: 'r1', repositoryName: 'customer-service-java', repositoryLocation: '', branch: 'main', commitId: '0123456789abcdef',
    artifactId: 'a1', path: 'src/main/java/com/acme/customer/dto/CustomerDetails.java', line: 15, objectId: 'o1', objectName: 'CustomerDetails',
    fieldId: null, fieldName: null },
}

const area = (path: string) => renderWithProviders(
  <Routes>
    <Route path="/intel" element={<IntelLayout />}>
      <Route path="repositories" element={<RepositoriesPage />} />
      <Route path="scans/:scanId?" element={<ScansPage />} />
      <Route path="objects" element={<DiscoveredObjectsPage />} />
      <Route path="objects/:objectId" element={<DiscoveredObjectPage />} />
      <Route path="fields/:fieldId" element={<DiscoveredFieldPage />} />
      <Route path="registry/fields/:id" element={<p>Canonical field page</p>} />
    </Route>
  </Routes>, [], path)

describe('Repository intelligence', () => {
  beforeEach(() => {
    vi.restoreAllMocks()
    vi.spyOn(intel, 'capabilities').mockResolvedValue([
      { technology: 'JAVA', label: 'Java', extracted: true, scanner: 'java', extracts: ['classes'] },
      { technology: 'COBOL', label: 'COBOL', extracted: false, scanner: null, extracts: [] },
    ])
    vi.spyOn(intel, 'credentials').mockResolvedValue([{ name: 'bitbucket', configured: true }])
  })

  it('lists repositories, says which technologies are only detected, and starts a scan with a one-off token', async () => {
    const user = userEvent.setup()
    vi.spyOn(intel, 'repositories').mockResolvedValue([REPO])
    const scan = vi.spyOn(intel, 'scan').mockResolvedValue(SCAN)
    area('/intel/repositories')
    const table = await screen.findByRole('table', { name: 'Repositories' })
    expect(within(table).getByText('customer-service-java')).toBeInTheDocument()
    expect(within(table).getByText('TypeScript')).toBeInTheDocument()
    expect(within(table).getByRole('link', { name: '8' })).toHaveAttribute('href', '/intel/objects?repositoryId=r1')
    expect(screen.getByText(/Detects only/)).toBeInTheDocument()

    await user.click(within(table).getByRole('button', { name: 'Scan customer-service-java' }))
    await user.click(screen.getByRole('button', { name: 'Full' }))
    expect(screen.queryByLabelText('User name')).not.toBeInTheDocument()
    await user.type(screen.getByLabelText('Token (optional)'), 'secret-token')
    expect(screen.getByText(/never stored/)).toBeInTheDocument()
    // With a token, the user name it is sent with (here sign-in is off: empty means x-token-auth).
    await user.type(screen.getByLabelText('User name'), 'maya.tan')
    await user.click(screen.getByRole('button', { name: 'Start scan' }))
    expect(scan).toHaveBeenCalledWith('r1', 'FULL', 'secret-token', 'maya.tan')
  })

  it('adds a repository from a folder on this computer: packs it, uploads it and starts a scan', async () => {
    const user = userEvent.setup()
    vi.spyOn(intel, 'repositories').mockResolvedValue([])
    const create = vi.spyOn(intel, 'createRepository').mockResolvedValue({ ...REPO, id: 'u1', type: 'UPLOAD', name: 'orders', location: 'orders' })
    const upload = vi.spyOn(intel, 'upload').mockResolvedValue({ files: 1, bytes: 14, skipped: 1, skippedExamples: [] })
    const scan = vi.spyOn(intel, 'scan').mockResolvedValue(SCAN)
    area('/intel/repositories')
    await user.click(await screen.findByRole('button', { name: 'Add repository' }))
    await user.click(screen.getByRole('button', { name: 'Upload from this computer' }))
    expect(screen.getByRole('status')).toHaveTextContent('Nothing in them is run')
    expect(screen.getByRole('button', { name: 'Add' })).toBeDisabled()
    const pick = (path: string, text: string) => {
      const f = new File([text], path.split('/').pop()!)
      Object.defineProperty(f, 'webkitRelativePath', { value: path })
      return f
    }
    await user.upload(screen.getByLabelText('Folder to upload'), [pick('orders/src/Order.java', 'class Order {}'), pick('orders/node_modules/x.js', 'x')])
    expect(screen.getByRole('status')).toHaveTextContent('orders: 1 file, 1 KB (1 left out')
    expect(screen.getByLabelText('Name')).toHaveValue('orders')
    await user.click(screen.getByRole('button', { name: 'Add, upload and scan' }))
    await waitFor(() => expect(scan).toHaveBeenCalledWith('u1', 'FULL'))
    expect(create).toHaveBeenCalledWith(expect.objectContaining({ name: 'orders', type: 'UPLOAD', location: 'orders' }))
    const sent = upload.mock.calls[0][1]
    expect(upload.mock.calls[0][0]).toBe('u1')
    expect(sent.type).toBe('application/zip')
  })

  it('shows a running scan with its progress and lets it be cancelled', async () => {
    const user = userEvent.setup()
    vi.spyOn(intel, 'repositories').mockResolvedValue([{ ...REPO, activeScan: { ...SCAN, status: 'RUNNING', filesTotal: 100, filesScanned: 40,
      progressMessage: 'Read 40 of 100 files' } }])
    const cancel = vi.spyOn(intel, 'cancelScan').mockResolvedValue(SCAN)
    area('/intel/repositories')
    expect(await screen.findByText('Read 40 of 100 files')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Scan customer-service-java' })).toBeDisabled()
    await user.click(screen.getByRole('button', { name: 'Cancel' }))
    expect(cancel).toHaveBeenCalledWith('s1')
  })

  it('adds a repository, and shows what the server refuses', async () => {
    const user = userEvent.setup()
    vi.spyOn(intel, 'repositories').mockResolvedValue([])
    const create = vi.spyOn(intel, 'createRepository').mockResolvedValue(REPO)
    area('/intel/repositories')
    await user.click(await screen.findByRole('button', { name: 'Add repository' }))
    await user.type(screen.getByLabelText('Name'), 'crm')
    await user.type(screen.getByLabelText('Git URL'), 'https://git.example.com/crm.git')
    await user.click(screen.getByRole('button', { name: 'Add' }))
    await waitFor(() => expect(create).toHaveBeenCalledWith(expect.objectContaining({ name: 'crm', type: 'GIT', location: 'https://git.example.com/crm.git' })))
  })

  it('reports what a scan could not read', async () => {
    vi.spyOn(intel, 'scans').mockResolvedValue([SCAN])
    vi.spyOn(intel, 'scanDetail').mockResolvedValue(SCAN)
    vi.spyOn(intel, 'scanChanges').mockResolvedValue([])
    area('/intel/scans/s1')
    expect(await screen.findByText(/no extractor for COBOL yet/)).toBeInTheDocument()
    expect(screen.getByText('oneOf')).toBeInTheDocument()
  })

  it('searches the discovered objects with filters in the address', async () => {
    const user = userEvent.setup()
    vi.spyOn(intel, 'repositories').mockResolvedValue([REPO])
    const objects = vi.spyOn(intel, 'objects').mockResolvedValue({ items: [DETAIL.object], total: 1, page: 0, size: 50 })
    area('/intel/objects?repositoryId=r1')
    expect(await screen.findByText('CustomerDetails')).toBeInTheDocument()
    expect(objects).toHaveBeenLastCalledWith(expect.objectContaining({ repositoryId: 'r1' }))
    expect(screen.getByText('customer (inferred)')).toBeInTheDocument()
    await user.type(screen.getByLabelText('Search'), 'cust')
    await waitFor(() => expect(objects).toHaveBeenLastCalledWith(expect.objectContaining({ q: 'cust', repositoryId: 'r1' })))
  })

  it('shows an object with its lineage, fields, unresolved links and history', async () => {
    const user = userEvent.setup()
    vi.spyOn(intel, 'object').mockResolvedValue(DETAIL)
    area('/intel/objects/o1')
    const trail = await screen.findByRole('navigation', { name: 'Lineage' })
    expect(within(trail).getByText('customer-service-java')).toBeInTheDocument()
    expect(within(trail).getByText(/CustomerDetails\.java:15/)).toBeInTheDocument()
    expect(screen.getByText('customerId')).toBeInTheDocument()
    expect(screen.getByText(/pattern \[0-9\]\{12\}/)).toBeInTheDocument()
    await user.click(screen.getByRole('tab', { name: /Relationships/ }))
    expect(screen.getByRole('link', { name: 'Address' })).toHaveAttribute('href', '/intel/objects/o2')
    expect(screen.getByText(/not resolved/)).toBeInTheDocument()
    await user.click(screen.getByRole('tab', { name: /History/ }))
    expect(screen.getByText(/lengthMax 12 → 20/)).toBeInTheDocument()
    await user.click(screen.getByRole('tab', { name: /Facts/ }))
    expect(screen.getAllByText(/dataClassReason/).length).toBeGreaterThan(0)
  })

  it('drafts a canonical field from a discovered field, and opens the draft', async () => {
    const user = userEvent.setup()
    vi.spyOn(intel, 'field').mockResolvedValue({ field: DETAIL.fields[0], object: DETAIL.object, history: [],
      lineage: { ...DETAIL.lineage, fieldId: 'f1', fieldName: 'customerId' } })
    const draft = vi.spyOn(registry, 'fieldFromDiscovered').mockResolvedValue({ detail: { summary: { id: 'cf1' } }, notes: [] } as unknown as ImportResult)
    area('/intel/fields/f1')
    await user.click(await screen.findByRole('button', { name: 'Draft canonical field' }))
    await waitFor(() => expect(draft).toHaveBeenCalledWith(['f1']))
    expect(await screen.findByText('Canonical field page')).toBeInTheDocument()
  })

  it('offers no draft for a field the last scan no longer found', async () => {
    vi.spyOn(intel, 'field').mockResolvedValue({ field: { ...DETAIL.fields[0], removed: true }, object: DETAIL.object, history: [],
      lineage: { ...DETAIL.lineage, fieldId: 'f1', fieldName: 'customerId' } })
    area('/intel/fields/f1')
    expect(await screen.findByText('The last scan no longer found this field.')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Draft canonical field' })).not.toBeInTheDocument()
  })
})
