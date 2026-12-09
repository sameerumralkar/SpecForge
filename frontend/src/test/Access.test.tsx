import { beforeEach, describe, expect, it, vi } from 'vitest'
import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { Route, Routes } from 'react-router'
import { api } from '../api/client'
import type { Capability, Change, Feature, Me, Project, ReferenceData, Role } from '../api/types'
import { AuthGate } from '../components/auth/AuthGate'
import { ChangesPage } from '../pages/ChangesPage'
import { AdminPage } from '../pages/AdminPage'
import { CapabilitiesPage } from '../pages/CapabilitiesPage'
import { EditorHeader } from '../components/EditorHeader'
import { ChangeBanner } from '../components/changes/ChangeBanner'
import { EditLockContext, useProjectLock } from '../lib/access'
import { renderWithProviders } from './render'

const ALL: Feature[] = ['PROJECT_VIEW', 'REPORTS_VIEW', 'CODE_DOWNLOAD', 'PROJECT_CREATE', 'PROJECT_SETTINGS', 'CAPABILITY_EDIT', 'ENDPOINT_EDIT',
  'OBJECT_EDIT', 'CHANGE_SUBMIT', 'CHANGE_APPROVE', 'USER_ADMIN', 'ROLE_ADMIN', 'REFERENCE_DATA_ADMIN', 'AUDIT_VIEW']
const me = (username: string, features: Feature[], roles = ['SA Maker']): Me => ({
  authEnabled: true, approval: true, signedIn: true, methods: [],
  user: { id: 'u-' + username, username, displayName: null, email: null, source: 'BUILTIN', roles, features, mustChangePassword: false },
})
const MAKER = me('maya', ['PROJECT_VIEW', 'PROJECT_SETTINGS', 'ENDPOINT_EDIT', 'CAPABILITY_EDIT', 'CHANGE_SUBMIT'])
const CHECKER = me('chen', ['PROJECT_VIEW', 'CHANGE_APPROVE'], ['SA Checker'])
const VIEWER = me('vic', ['PROJECT_VIEW'], ['Viewer'])
const ADMIN = me('admin', ALL, ['Admin'])

const project = (over: Partial<Project> = {}): Project => ({
  id: 'p', name: 'Orders', basePackage: 'com.example', version: '1.0.0', description: '', defaultImplementationStyle: 'IMPLEMENTATION_CLASS',
  allowCircularReferences: false, payloadCount: 0, endpointCount: 0, createdAt: '2026-01-01T00:00:00Z', updatedAt: '2026-01-01T00:00:00Z', ...over,
})

/** An editor header inside a project's lock, as ProjectLayout gives it. */
function LockedHeader({ p }: { p: Project }) {
  const lock = useProjectLock(p)
  return (
    <EditLockContext.Provider value={lock}>
      <ChangeBanner project={p} />
      <EditorHeader title="Endpoint" dirty onSave={() => undefined} onDiscard={() => undefined} />
    </EditLockContext.Provider>
  )
}

describe('Sign-in', () => {
  beforeEach(() => vi.restoreAllMocks())

  it('offers every way to sign in and lets the person in', async () => {
    const user = userEvent.setup()
    const signedOut: Me = { authEnabled: true, approval: true, signedIn: false, user: null,
      methods: [{ source: 'BUILTIN', label: 'SpecForge account' }, { source: 'BITBUCKET', label: 'Bitbucket' }] }
    const signIn = vi.spyOn(api, 'signIn').mockResolvedValue(MAKER)
    renderWithProviders(<AuthGate><p>The app</p></AuthGate>, [[['me'], signedOut]])
    expect(screen.queryByText('The app')).not.toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Bitbucket' }))
    expect(screen.getByText(/access token/)).toBeInTheDocument()
    await user.type(screen.getByLabelText(/^Username/), 'maya')
    await user.type(screen.getByLabelText(/^Password/), 'secret-token')
    await user.click(screen.getByRole('button', { name: 'Sign in' }))
    expect(signIn).toHaveBeenCalledWith('maya', 'secret-token', 'BITBUCKET')
    expect(await screen.findByText('The app')).toBeInTheDocument()
  })

  it('shows why a sign-in failed', async () => {
    const user = userEvent.setup()
    vi.spyOn(api, 'signIn').mockRejectedValue(new Error('Wrong username or password.'))
    renderWithProviders(<AuthGate><p>The app</p></AuthGate>, [[['me'], { authEnabled: true, approval: false, signedIn: false, user: null, methods: [] }]])
    await user.type(screen.getByLabelText(/^Username/), 'x')
    await user.type(screen.getByLabelText(/^Password/), 'y')
    await user.click(screen.getByRole('button', { name: 'Sign in' }))
    expect(await screen.findByText('Wrong username or password.')).toBeInTheDocument()
  })

  it('asks for a new password first when an admin set it', () => {
    const forced = me('new', ['PROJECT_VIEW'])
    forced.user!.mustChangePassword = true
    renderWithProviders(<AuthGate><p>The app</p></AuthGate>, [[['me'], forced]])
    expect(screen.getByText('Choose your own password')).toBeInTheDocument()
    expect(screen.queryByText('The app')).not.toBeInTheDocument()
  })
})

describe('Live projects and working copies', () => {
  beforeEach(() => vi.restoreAllMocks())

  it('locks a live project for a maker and offers to start a change', async () => {
    const user = userEvent.setup()
    const start = vi.spyOn(api, 'startChange').mockResolvedValue({ id: 'ch1', draftId: 'd1' } as Change)
    renderWithProviders(<LockedHeader p={project()} />, [[['me'], MAKER]])
    expect(screen.getByText('Read only')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Save' })).toBeDisabled()
    await user.click(screen.getByRole('button', { name: 'Start a change' }))
    await user.type(screen.getByLabelText('What is it for?'), 'Add refunds')
    await user.click(screen.getByRole('button', { name: 'Start the change' }))
    expect(start).toHaveBeenCalledWith('p', 'UPDATE', 'Add refunds', '')
  })

  it('lets the maker edit their own working copy, but nobody else', () => {
    const draft = project({ id: 'd1', draft: true, draftOf: 'p',
      openChange: { id: 'ch1', kind: 'UPDATE', status: 'DRAFT', maker: 'maya', title: 'Add refunds', draftId: 'd1', projectId: 'p', libraryDraft: false } })
    const { unmount } = renderWithProviders(<LockedHeader p={draft} />, [[['me'], MAKER]])
    expect(screen.queryByText('Read only')).not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Save' })).toBeEnabled()
    expect(screen.getByText(/Working copy · Add refunds · being worked on/)).toBeInTheDocument()
    unmount()
    renderWithProviders(<LockedHeader p={draft} />, [[['me'], me('other', MAKER.user!.features)]])
    expect(screen.getByText('Read only')).toBeInTheDocument()
  })

  it('locks everything for a viewer', () => {
    renderWithProviders(<LockedHeader p={project()} />, [[['me'], VIEWER]])
    expect(screen.getByRole('button', { name: 'Save' })).toBeDisabled()
    expect(screen.queryByRole('button', { name: 'Start a change' })).not.toBeInTheDocument()
  })
})

const submitted: Change = {
  id: 'ch1', kind: 'UPDATE', status: 'SUBMITTED', projectId: 'p', draftId: 'd1', projectName: 'Orders', library: false, title: 'Add refunds',
  description: 'For the card team', maker: 'maya', createdAt: '2026-01-01T00:00:00Z', submittedAt: '2026-01-02T00:00:00Z', checker: null,
  decidedAt: null, decisionComment: null, mine: false, canEdit: false, canApprove: true, stale: false,
  summary: { added: 1, removed: 0, changed: 1 },
  items: [
    { section: 'Payloads', key: 'Refund', change: 'ADDED', before: null, after: { name: 'Refund' } },
    { section: 'Endpoints', key: 'pay', change: 'CHANGED', before: { name: 'pay', summary: 'Pay' }, after: { name: 'pay', summary: 'Pay now' }, fromVersion: 2, toVersion: 3 },
  ],
}

describe('Changes', () => {
  beforeEach(() => vi.restoreAllMocks())

  const page = (who: Me, change: Change) => renderWithProviders(
    <Routes><Route path="/changes/:changeId?" element={<ChangesPage />} /></Routes>,
    [[['me'], who], [['changes', 'open'], [change]], [['changes', 'one', change.id], change]], `/changes/${change.id}`)

  it('shows a checker what changes, item by item, and lets them approve', async () => {
    const user = userEvent.setup()
    const approve = vi.spyOn(api, 'approveChange').mockResolvedValue({ ...submitted, status: 'APPROVED', canApprove: false })
    vi.spyOn(api, 'changes').mockResolvedValue([submitted])
    page(CHECKER, submitted)
    expect(screen.getByText('What it does: 1 added, 1 changed')).toBeInTheDocument()
    expect(screen.getByText('For the card team')).toBeInTheDocument()
    expect(screen.getByLabelText('versions of pay')).toHaveTextContent('v2 → v3')
    await user.click(screen.getByRole('button', { name: 'changed pay' }))
    expect(within(await screen.findByLabelText('Diff')).getByText(/Pay now/)).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Approve…' }))
    await user.click(within(screen.getByRole('dialog')).getByRole('button', { name: 'Approve' }))
    expect(approve).toHaveBeenCalledWith('ch1', '')
  })

  it('needs a reason to send a change back', async () => {
    const user = userEvent.setup()
    const reject = vi.spyOn(api, 'rejectChange').mockResolvedValue({ ...submitted, status: 'REJECTED' })
    vi.spyOn(api, 'changes').mockResolvedValue([submitted])
    page(CHECKER, submitted)
    await user.click(screen.getByRole('button', { name: 'Send back…' }))
    const dialog = screen.getByRole('dialog')
    expect(within(dialog).getByRole('button', { name: 'Send back' })).toBeDisabled()
    await user.type(within(dialog).getByLabelText(/What needs to change/), 'Add a total')
    await user.click(within(dialog).getByRole('button', { name: 'Send back' }))
    expect(reject).toHaveBeenCalledWith('ch1', 'Add a total')
  })

  it('lets the maker submit, withdraw or cancel, but never approve their own', () => {
    page(MAKER, { ...submitted, status: 'DRAFT', mine: true, canEdit: true, canApprove: false })
    expect(screen.getByRole('button', { name: 'Submit for approval' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Edit the working copy' })).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Approve…' })).not.toBeInTheDocument()
  })
})

const ROLES: Role[] = [
  { id: 'r1', name: 'Viewer', description: null, systemRole: true, features: ['PROJECT_VIEW'], users: 2 },
  { id: 'r2', name: 'SA Checker', description: null, systemRole: true, features: ['PROJECT_VIEW', 'CHANGE_APPROVE'], users: 1 },
]
const REFERENCE: ReferenceData = {
  channels: [{ id: 'v1', kind: 'CHANNEL', code: 'PIB', label: null, position: 0, active: true, usedBy: 3 },
    { id: 'v2', kind: 'CHANNEL', code: 'TMRW', label: null, position: 1, active: true, usedBy: 0 }],
  segments: [{ id: 'v3', kind: 'SEGMENT', code: 'P', label: 'PFS Mass', position: 0, active: true, usedBy: 0 }],
  entities: [{ id: 'v4', kind: 'ENTITY', code: 'SG', label: 'Singapore', position: 0, active: true, usedBy: 0 },
    { id: 'v5', kind: 'ENTITY', code: 'MY', label: 'Malaysia', position: 1, active: false, usedBy: 1 }],
  applications: [{ id: 'a1', kind: 'APPLICATION', code: 'Payments Hub', label: 'Card payments', position: 0, active: true, usedBy: 2 },
    { id: 'a2', kind: 'APPLICATION', code: 'Old Core', label: null, position: 1, active: false, usedBy: 0 }],
  repositories: [{ id: 'r1', kind: 'REPOSITORY', code: 'payments/card-api', label: null, position: 0, active: true, usedBy: 1 }],
}

describe('Administration', () => {
  beforeEach(() => vi.restoreAllMocks())

  it('edits the role matrix and saves only the roles that changed', async () => {
    const user = userEvent.setup()
    const update = vi.spyOn(api, 'updateRole').mockResolvedValue(ROLES[0])
    vi.spyOn(api, 'roles').mockResolvedValue(ROLES)
    renderWithProviders(<Routes><Route path="/admin/:tab?" element={<AdminPage />} /></Routes>, [
      [['me'], ADMIN], [['admin', 'roles'], ROLES],
      [['admin', 'features'], [
        { feature: 'PROJECT_VIEW', group: 'Viewing', label: 'View projects', description: '' },
        { feature: 'REPORTS_VIEW', group: 'Viewing', label: 'View reports', description: '' },
        { feature: 'CHANGE_APPROVE', group: 'Approval', label: 'Approve changes (checker)', description: '' }]],
    ], '/admin/roles')
    const matrix = screen.getByRole('table', { name: 'Role matrix' })
    expect(within(matrix).getByRole('checkbox', { name: 'SA Checker: Approve changes (checker)' })).toBeChecked()
    await user.click(within(matrix).getByRole('checkbox', { name: 'Viewer: View reports' }))
    await user.click(screen.getByRole('button', { name: 'Save (1)' }))
    expect(update).toHaveBeenCalledWith('r1', { name: 'Viewer', description: null, features: ['PROJECT_VIEW', 'REPORTS_VIEW'] })
    expect(update).toHaveBeenCalledTimes(1)
  })

  it('manages channels, segments and entities', async () => {
    const user = userEvent.setup()
    const create = vi.spyOn(api, 'createReferenceValue').mockResolvedValue(REFERENCE.channels[0])
    vi.spyOn(api, 'referenceData').mockResolvedValue(REFERENCE)
    renderWithProviders(<Routes><Route path="/admin/:tab?" element={<AdminPage />} /></Routes>,
      [[['me'], ADMIN], [['reference-data'], REFERENCE]], '/admin/reference-data')
    const channels = screen.getByRole('table', { name: 'Channel values' })
    expect(within(channels).getByRole('button', { name: 'Delete PIB' })).toBeDisabled() // in use: retire instead
    expect(within(screen.getByRole('table', { name: 'Entity values' })).getByText('retired')).toBeInTheDocument()
    await user.type(screen.getByLabelText('New channel code'), 'WSM')
    await user.click(within(screen.getByLabelText('New channel code').closest('form')!).getByRole('button', { name: 'Add' }))
    expect(create).toHaveBeenCalledWith('CHANNEL', { code: 'WSM', label: null })
  })

  it('maintains applications and repositories on their own tab, with their own permission', async () => {
    const user = userEvent.setup()
    const create = vi.spyOn(api, 'createReferenceValue').mockResolvedValue(REFERENCE.repositories[0])
    vi.spyOn(api, 'referenceData').mockResolvedValue(REFERENCE)
    renderWithProviders(<Routes><Route path="/admin/:tab?" element={<AdminPage />} /></Routes>,
      [[['me'], me('apps', ['PROJECT_VIEW', 'APPLICATION_ADMIN'])], [['reference-data'], REFERENCE]], '/admin/applications')
    expect(screen.getByRole('tab', { name: 'Applications and repositories' })).toBeInTheDocument()
    expect(screen.queryByRole('tab', { name: 'Channel, segment, entity' })).not.toBeInTheDocument()
    expect(within(screen.getByRole('table', { name: 'Application values' })).getByText('2 endpoints')).toBeInTheDocument()
    await user.type(screen.getByLabelText('New repository code'), 'lending/loan-api')
    await user.click(within(screen.getByLabelText('New repository code').closest('form')!).getByRole('button', { name: 'Add' }))
    expect(create).toHaveBeenCalledWith('REPOSITORY', { code: 'lending/loan-api', label: null, application: null })
  })

  it('flags a SpecForge account that has no password yet, and offers only SpecForge and Bitbucket sign-in', async () => {
    const user = userEvent.setup()
    const users = [
      { id: 'u1', username: 'alice', displayName: 'Alice Tan', email: null, source: 'BUILTIN', active: true, locked: false,
        mustChangePassword: true, createdAt: '2026-01-01T00:00:00Z', lastLoginAt: null, roleIds: ['r1'], roles: ['Viewer'], hasPassword: false },
      { id: 'u2', username: 'bob', displayName: null, email: null, source: 'BITBUCKET', active: true, locked: false,
        mustChangePassword: false, createdAt: '2026-01-01T00:00:00Z', lastLoginAt: null, roleIds: ['r1'], roles: ['Viewer'], hasPassword: false },
    ]
    vi.spyOn(api, 'users').mockResolvedValue(users as never)
    vi.spyOn(api, 'roles').mockResolvedValue(ROLES)
    renderWithProviders(<Routes><Route path="/admin/:tab?" element={<AdminPage />} /></Routes>,
      [[['me'], ADMIN], [['admin', 'users'], users], [['admin', 'roles'], ROLES]], '/admin/users')
    expect(await screen.findAllByText('No password yet')).toHaveLength(1)
    await user.click(screen.getByRole('button', { name: 'Add user' }))
    await user.click(screen.getByRole('combobox', { name: 'Signs in with' }))
    const options = within(screen.getByRole('listbox')).getAllByRole('option').map((o) => o.textContent)
    expect(options.join(' ')).not.toMatch(/LDAP/)
    expect(options).toHaveLength(2)
  })

  it('shows only the tabs a role allows', () => {
    renderWithProviders(<Routes><Route path="/admin/:tab?" element={<AdminPage />} /></Routes>,
      [[['me'], me('ref', ['PROJECT_VIEW', 'REFERENCE_DATA_ADMIN'])], [['reference-data'], REFERENCE]], '/admin')
    expect(screen.getByRole('tab', { name: 'Channel, segment, entity' })).toBeInTheDocument()
    expect(screen.queryByRole('tab', { name: 'Users' })).not.toBeInTheDocument()
  })
})

describe('Endpoint application and repository', () => {
  it('picks them from drop-downs, never a retired one, and can clear them', async () => {
    const user = userEvent.setup()
    const { EndpointDefinition } = await import('../editors/EndpointDefinition')
    const onChange = vi.fn()
    const value = { kind: 'REST' as const, name: 'pay', summary: '', description: '', tags: [], implementationStyle: null, parameters: [],
      httpMethod: 'POST' as const, path: '/pay', requestPayloadId: null, responses: [], security: [], channel: null, operation: null,
      protocol: null, messagePayloadId: null, application: '', repository: 'payments/card-api' }
    renderWithProviders(<EndpointDefinition value={value} onChange={onChange} allTags={[]} error={null} />, [[['reference-data'], REFERENCE]])
    await user.click(screen.getByRole('combobox', { name: 'Application' }))
    expect(screen.queryByRole('option', { name: /Old Core/ })).not.toBeInTheDocument()
    await user.click(screen.getByRole('option', { name: 'Payments Hub – Card payments' }))
    expect(onChange).toHaveBeenLastCalledWith(expect.objectContaining({ application: 'Payments Hub' }))
    await user.click(screen.getByRole('combobox', { name: 'Repository' }))
    await user.click(screen.getByRole('option', { name: 'None' }))
    expect(onChange).toHaveBeenLastCalledWith(expect.objectContaining({ repository: '' }))
  })
})

describe('Applications and their repositories', () => {
  const LINKED = {
    ...REFERENCE,
    applications: [{ id: 'a1', kind: 'APPLICATION', code: 'Payments Hub', label: null, position: 0, active: true, usedBy: 0 },
      { id: 'a3', kind: 'APPLICATION', code: 'Lending', label: null, position: 1, active: true, usedBy: 0 }],
    repositories: [{ id: 'r1', kind: 'REPOSITORY', code: 'payments/card-api', label: null, position: 0, active: true, usedBy: 0, application: 'Payments Hub' },
      { id: 'r2', kind: 'REPOSITORY', code: 'lending/loan-api', label: null, position: 1, active: true, usedBy: 0, application: 'Lending' },
      { id: 'r3', kind: 'REPOSITORY', code: 'shared/common', label: null, position: 2, active: true, usedBy: 0, application: null }],
  } as ReferenceData

  it('offers the chosen application\'s repositories, and a repository brings its application', async () => {
    const user = userEvent.setup()
    const { NewEndpointDialog } = await import('../components/NewEndpointDialog')
    const create = vi.spyOn(api, 'createEndpoint').mockResolvedValue({ id: 'e9' } as never)
    renderWithProviders(<NewEndpointDialog projectId="p" open onClose={() => undefined} onCreated={() => undefined} />,
      [[['reference-data'], LINKED], [['projects', 'p', 'payloads'], []]])
    await user.type(screen.getByLabelText(/^Name/), 'refund')
    // A repository first: its application comes with it.
    await user.click(screen.getByRole('combobox', { name: 'Repository' }))
    await user.click(screen.getByRole('option', { name: 'lending/loan-api' }))
    expect(screen.getByRole('combobox', { name: 'Application' })).toHaveTextContent('Lending')
    // Another application drops a repository of a different one, and offers its own (and those of none).
    await user.click(screen.getByRole('combobox', { name: 'Application' }))
    await user.click(screen.getByRole('option', { name: 'Payments Hub' }))
    expect(screen.getByRole('combobox', { name: 'Repository' })).toHaveTextContent('None')
    await user.click(screen.getByRole('combobox', { name: 'Repository' }))
    expect(screen.getByRole('option', { name: 'payments/card-api' })).toBeInTheDocument()
    expect(screen.getByRole('option', { name: 'shared/common' })).toBeInTheDocument()
    expect(screen.queryByRole('option', { name: 'lending/loan-api' })).not.toBeInTheDocument()
    await user.click(screen.getByRole('option', { name: 'payments/card-api' }))
    await user.click(screen.getByRole('button', { name: 'Create' }))
    await waitFor(() => expect(create).toHaveBeenCalledWith('p', expect.objectContaining({ application: 'Payments Hub', repository: 'payments/card-api' })))
  })

  it('lets admins put a repository under an application', async () => {
    const user = userEvent.setup()
    const update = vi.spyOn(api, 'updateReferenceValue').mockResolvedValue(LINKED.repositories[2])
    vi.spyOn(api, 'referenceData').mockResolvedValue(LINKED)
    renderWithProviders(<Routes><Route path="/admin/:tab?" element={<AdminPage />} /></Routes>,
      [[['me'], me('apps', ['PROJECT_VIEW', 'APPLICATION_ADMIN'])], [['reference-data'], LINKED]], '/admin/applications')
    const repos = screen.getByRole('table', { name: 'Repository values' })
    expect(within(repos).getByLabelText('payments/card-api application')).toHaveTextContent('Payments Hub')
    await user.click(within(repos).getByLabelText('shared/common application'))
    await user.click(screen.getByRole('option', { name: 'Lending' }))
    expect(update).toHaveBeenCalledWith('REPOSITORY', 'r3', expect.objectContaining({ code: 'shared/common', application: 'Lending' }))
  })
})

describe('New endpoint dialog', () => {
  it('sets the application and repository when the endpoint is made', async () => {
    const user = userEvent.setup()
    const { NewEndpointDialog } = await import('../components/NewEndpointDialog')
    const create = vi.spyOn(api, 'createEndpoint').mockResolvedValue({ id: 'e9' } as never)
    const onCreated = vi.fn()
    renderWithProviders(<NewEndpointDialog projectId="p" open onClose={() => undefined} onCreated={onCreated} />,
      [[['reference-data'], REFERENCE], [['projects', 'p', 'payloads'], []]])
    await user.type(screen.getByLabelText(/^Name/), 'refund')
    await user.click(screen.getByRole('combobox', { name: 'Application' }))
    expect(screen.queryByRole('option', { name: /Old Core/ })).not.toBeInTheDocument()
    await user.click(screen.getByRole('option', { name: 'Payments Hub – Card payments' }))
    await user.click(screen.getByRole('combobox', { name: 'Repository' }))
    await user.click(screen.getByRole('option', { name: 'payments/card-api' }))
    await user.click(screen.getByRole('button', { name: 'Create' }))
    await waitFor(() => expect(create).toHaveBeenCalledWith('p', expect.objectContaining({
      name: 'refund', application: 'Payments Hub', repository: 'payments/card-api' })))
    expect(onCreated).toHaveBeenCalled()
  })
})

describe('Capability classification', () => {
  beforeEach(() => vi.restoreAllMocks())

  const cap = (id: string, parentId: string | null, level: number, name: string, extra: Partial<Capability> = {}): Capability => ({
    id, projectId: 'p', parentId, level, levelName: `Level ${level}`, position: 0, name, code: null, description: null, path: [name],
    endpointIds: [], apiCount: 0, childCount: 0, channels: [], segments: [], entities: [], ...extra,
  })
  const caps = [cap('c1', null, 1, 'Payments', { channels: ['PIB'] }), cap('c2', 'c1', 2, 'Cards', { entities: ['SG'] }), cap('c3', null, 1, 'Lending')]
  const page = (path = '/projects/p/capabilities') => renderWithProviders(
    <Routes><Route path="/projects/:projectId/capabilities" element={<CapabilitiesPage />} /></Routes>, [
      [['projects', 'p', 'capabilities'], caps], [['projects', 'p', 'capabilities', 'levels'], { levels: Array.from({ length: 8 }, (_, i) => `Level ${i + 1}`) }],
      [['projects', 'p', 'endpoints'], []], [['reference-data'], REFERENCE], [['projects', 'p', 'capabilities', 'c2', 'apis'], []],
    ], path)

  it('shows a capability\'s values and filters the tree by them', async () => {
    const user = userEvent.setup()
    page('/projects/p/capabilities?c=c2')
    expect(within(screen.getByLabelText('Classification')).getByText('SG')).toBeInTheDocument()
    const map = screen.getByRole('list', { name: 'Capability map' })
    expect(within(map).getByRole('button', { name: 'Lending, L1' })).toBeInTheDocument()
    await user.click(screen.getByLabelText('Entity'))
    await user.click(screen.getByRole('option', { name: 'SG – Singapore' }))
    await user.keyboard('{Escape}')
    expect(within(map).queryByRole('button', { name: 'Lending, L1' })).not.toBeInTheDocument()
    expect(within(map).getByRole('button', { name: 'Cards, L2' })).toBeInTheDocument()
    expect(within(map).getByRole('button', { name: 'Payments, L1' })).toBeInTheDocument() // above it, for context
  })

  it('picks several values when creating a capability, but never a retired one', async () => {
    const user = userEvent.setup()
    const create = vi.spyOn(api, 'createCapability').mockResolvedValue(caps[0])
    page()
    await user.click(screen.getByRole('button', { name: 'New L1 capability' }))
    const dialog = screen.getByRole('dialog')
    await user.type(within(dialog).getByLabelText(/^Name/), 'Wealth')
    await user.click(within(dialog).getByLabelText('Channels (optional)'))
    await user.click(screen.getByRole('option', { name: 'PIB' }))
    await user.click(within(dialog).getByLabelText('Channels (optional)'))
    await user.click(screen.getByRole('option', { name: 'TMRW' }))
    await user.click(within(dialog).getByLabelText('Entities (optional)'))
    expect(screen.queryByRole('option', { name: 'MY – Malaysia' })).not.toBeInTheDocument()
    await user.click(screen.getByRole('option', { name: 'SG – Singapore' }))
    await user.click(within(dialog).getByRole('button', { name: 'Create' }))
    await waitFor(() => expect(create).toHaveBeenCalledWith('p', expect.objectContaining({ name: 'Wealth', channels: ['PIB', 'TMRW'], entities: ['SG'], segments: [] })))
  })
})
