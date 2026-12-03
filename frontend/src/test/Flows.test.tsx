import { beforeEach, describe, expect, it, vi } from 'vitest'
import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { Route, Routes } from 'react-router'
import { api } from '../api/client'
import type { Capability, DiagramsView, Endpoint, Flow } from '../api/types'
import { FlowsPage } from '../pages/FlowsPage'
import { renderWithProviders } from './render'

const ep = (id: string, name: string, extra: Partial<Endpoint>): Endpoint =>
  ({ id, projectId: 'p', name, tags: [], parameters: [], responses: [], security: [], ruleCount: 0, ...extra }) as unknown as Endpoint
const ENDPOINTS = [
  ep('e1', 'createQrCode', { kind: 'REST', httpMethod: 'POST', path: '/qr-codes' }),
  ep('e2', 'initiatePayment', { kind: 'REST', httpMethod: 'POST', path: '/payments' }),
  ep('e3', 'handleSettlement', { kind: 'ASYNC', operation: 'RECEIVE', channel: 'fast.settlement.results' }),
]
const FLOW: Flow = {
  id: 'f1', projectId: 'p', name: 'Pay by QR', description: null, position: 0, detail: 'FULL', diagramId: 'flow-pay-by-qr',
  steps: [
    { endpointId: 'e1', endpointName: 'createQrCode', kind: 'REST', route: 'POST /qr-codes', actor: 'Merchant', note: null },
    { endpointId: 'e2', endpointName: 'initiatePayment', kind: 'REST', route: 'POST /payments', actor: null, note: null },
  ],
}
const DIAGRAMS: DiagramsView = {
  problems: [],
  diagrams: [{ id: 'flow-pay-by-qr', kind: 'FLOW', title: 'Flow: Pay by QR', mermaid: 'sequenceDiagram\n  actor a1 as Merchant', plantuml: '@startuml\n@enduml' }],
} as DiagramsView

const page = (path = '/projects/p/flows/f1', flows: Flow[] = [FLOW]) => renderWithProviders(
  <Routes><Route path="/projects/:projectId/flows/:flowId?" element={<FlowsPage />} /></Routes>, [
    [['projects', 'p', 'flows'], flows], [['projects', 'p', 'endpoints'], ENDPOINTS], [['projects', 'p', 'diagrams'], DIAGRAMS],
  ], path)

describe('Flows', () => {
  beforeEach(() => vi.restoreAllMocks())

  it('edits the steps of a flow: order, who calls each API, and detail', async () => {
    const user = userEvent.setup()
    const update = vi.spyOn(api, 'updateFlow').mockResolvedValue(FLOW)
    vi.spyOn(api, 'flows').mockResolvedValue([FLOW])
    page()
    const steps = screen.getByRole('table', { name: 'Steps' })
    expect(within(steps).getByLabelText('Who for step 1')).toHaveValue('Merchant')
    expect(within(steps).getByLabelText('Who for step 2')).toHaveAttribute('placeholder', 'Client')
    await user.type(within(steps).getByLabelText('Who for step 2'), 'Customer app')
    await user.click(screen.getByRole('button', { name: 'Add an API' }))
    await user.click(screen.getByRole('button', { name: 'Move step 3 up' }))
    await user.click(screen.getByRole('combobox', { name: 'Detail' }))
    await user.click(screen.getByRole('option', { name: 'Calls between parties only' }))
    await user.click(screen.getByRole('button', { name: 'Save' }))
    await waitFor(() => expect(update).toHaveBeenCalledWith('p', 'f1', {
      name: 'Pay by QR', description: '', detail: 'CALLS',
      steps: [{ endpointId: 'e1', actor: 'Merchant', note: '' }, { endpointId: 'e3', actor: '', note: '' }, { endpointId: 'e2', actor: 'Customer app', note: '' }],
    }))
  })

  it('starts a flow from a capability with APIs', async () => {
    const user = userEvent.setup()
    const caps = [
      { id: 'c1', level: 1, name: 'Payments', apiCount: 3 }, { id: 'c2', level: 2, name: 'Merchant QR payments', apiCount: 3 }, { id: 'c3', level: 2, name: 'Refunds', apiCount: 0 },
    ] as Capability[]
    const create = vi.spyOn(api, 'flowFromCapability').mockResolvedValue(FLOW)
    vi.spyOn(api, 'flows').mockResolvedValue([FLOW])
    renderWithProviders(<Routes><Route path="/projects/:projectId/flows/:flowId?" element={<FlowsPage />} /></Routes>, [
      [['projects', 'p', 'flows'], []], [['projects', 'p', 'endpoints'], ENDPOINTS], [['projects', 'p', 'capabilities'], caps],
    ], '/projects/p/flows')
    expect(screen.getByText(/No flows yet/)).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'From a capability…' }))
    await user.click(screen.getByRole('combobox', { name: 'Capability' }))
    expect(screen.queryByRole('option', { name: /Refunds/ })).not.toBeInTheDocument()
    await user.click(screen.getByRole('option', { name: 'L2 · Merchant QR payments (3 APIs)' }))
    await user.click(screen.getByRole('button', { name: 'Create the flow' }))
    expect(create).toHaveBeenCalledWith('p', 'c2')
  })
})
