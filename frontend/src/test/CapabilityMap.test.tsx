import { describe, expect, it } from 'vitest'
import { screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { Route, Routes } from 'react-router'
import { CapabilityMapPage } from '../pages/CapabilityMapPage'
import { MapIndex } from '../lib/capabilityMap'
import { layout, wrap } from '../components/map/CapabilityRadial'
import { fieldUnder } from '../components/help/FieldHelpLayer'
import { fieldHelp } from '../lib/help'
import type { CapabilityMap, Project } from '../api/types'
import { renderWithProviders } from './render'

const levels = ['Domain', 'Area', 'Capability', 'Sub-capability', 'Function', 'Process', 'Activity', 'Task']
// Commerce (L1) › Ordering (L2) › … › Checkout (L8), with createOrder linked at L8.
const chain = levels.map((_, i) => ({
  id: `c${i + 1}`, parentId: i ? `c${i}` : null, level: i + 1, name: ['Commerce', 'Ordering', 'Order capture', 'Cart', 'Basket', 'Submit', 'Confirm', 'Checkout'][i],
  code: null, description: null, endpointIds: i === 7 ? ['e1'] : [],
}))
const map: CapabilityMap = {
  projectId: 'p1', projectName: 'Shop', levelNames: levels, capabilities: chain,
  endpoints: [
    { id: 'e1', name: 'createOrder', kind: 'REST', method: 'POST', path: '/orders', operation: null, channel: null, protocol: null, summary: 'Place an order',
      uses: [{ payloadId: 'order', how: 'request body' }, { payloadId: 'order', how: 'response 201' }, { payloadId: 'receipt', how: "rule 'To receipt'" }],
      rules: [{ id: 'r1', position: 1, name: 'To receipt', type: 'TRANSFORM', typeLabel: 'Transform / map', condition: 'total.value > 0', payloadIds: ['receipt'], errorCodes: 1 }] },
    { id: 'e2', name: 'ping', kind: 'REST', method: 'GET', path: '/ping', operation: null, channel: null, protocol: null, summary: null, uses: [], rules: [] },
  ],
  payloads: [
    { id: 'money', name: 'Money', role: 'OBJECT', description: null, fields: [
      { name: 'value', type: 'DECIMAL', itemType: null, required: true, refPayloadId: null, constraints: 'value 0..', description: null },
      { name: 'currency', type: 'STRING', itemType: null, required: true, refPayloadId: null, constraints: '', description: null }] },
    { id: 'order', name: 'Order', role: 'STRUCTURE', description: null, fields: [
      { name: 'id', type: 'UUID', itemType: null, required: true, refPayloadId: null, constraints: '', description: null },
      { name: 'total', type: 'OBJECT', itemType: null, required: true, refPayloadId: 'money', constraints: '', description: null }] },
    { id: 'receipt', name: 'Receipt', role: 'STRUCTURE', description: null, fields: [
      { name: 'id', type: 'UUID', itemType: null, required: false, refPayloadId: null, constraints: '', description: null }] },
  ],
}

const page = (view: 'radial' | 'where-used') => renderWithProviders(<Routes><Route path="/capability-map/:view?" element={<CapabilityMapPage />} /></Routes>, [
  [['projects'], [{ id: 'p1', name: 'Shop' }] as Project[]],
  [['reports', 'map', 'p1'], map],
], `/capability-map/${view}?project=p1`)

const column = (title: string) => screen.getByRole('region', { name: title })
const click = async (user: ReturnType<typeof userEvent.setup>, region: string, name: RegExp) =>
  user.click(within(column(region)).getByRole('button', { name }))

describe('Capability map', () => {
  it('walks paths, inventories and uses', () => {
    const index = new MapIndex(map)
    expect(index.pathOf('c3')).toEqual(['Commerce', 'Ordering', 'Order capture'])
    expect([...index.inventory('c1')]).toEqual(['e1'])
    expect(index.endpointsUsing('money').map((u) => u.how)).toEqual([['request body, through Order.total', 'response 201, through Order.total']])
    expect(index.endpointsUsing('receipt')[0]).toMatchObject({ direct: true, how: ["rule 'To receipt'"] })
    expect(index.fieldNames().find((f) => f.name === 'id')).toEqual({ name: 'id', payloads: 2, types: ['UUID'] })
  })

  it('opens an L1 capability as a radial and goes down to L8, endpoints, objects and fields, then back to L1', async () => {
    const user = userEvent.setup()
    page('radial')
    const panel = screen.getByRole('region', { name: 'Radial view' })
    expect(panel).toHaveTextContent('Choose an L1 capability')
    expect(screen.getByRole('list', { name: 'Endpoints not mapped to a capability' })).toHaveTextContent('ping')

    await user.click(within(screen.getByRole('list', { name: 'L1 capabilities' })).getByRole('button', { name: /Commerce/ }))
    const centre = () => within(panel).getByRole('group', { name: /and what is linked to it$/ })
    expect(centre()).toHaveAccessibleName('L1 Commerce and what is linked to it')
    // L1 → L8: each level's radial has the next level around it.
    for (let level = 2; level <= 8; level++) {
      const next = chain[level - 1]
      await user.click(within(centre()).getByRole('button', { name: `L${level} ${next.name}` }))
      expect(centre()).toHaveAccessibleName(`L${level} ${next.name} and what is linked to it`)
    }
    // L8 shows its endpoints.
    expect(within(panel).getByRole('list', { name: 'Endpoints' })).toHaveTextContent('createOrder')
    await user.click(within(centre()).getByRole('button', { name: 'POST createOrder' }))
    expect(within(panel).getByRole('list', { name: 'Objects' })).toHaveTextContent('Order')
    expect(within(panel).getByRole('list', { name: 'Processing rules' })).toHaveTextContent('1. To receipt')
    expect(within(panel).getByRole('link', { name: /Open in the editor/ })).toHaveAttribute('href', '/projects/p1/endpoints/e1')

    // An object shows its fields; a field holding an object opens that object; a plain field opens nothing.
    await user.click(within(centre()).getByRole('button', { name: 'structure Order' }))
    expect(within(panel).getByRole('list', { name: 'Fields' })).toHaveTextContent('id')
    expect(within(centre()).queryByRole('button', { name: 'UUID id' })).not.toBeInTheDocument()
    await user.click(within(centre()).getByRole('button', { name: 'object total' }))
    expect(centre()).toHaveAccessibleName('object Money and what is linked to it')
    expect(screen.getByRole('navigation', { name: 'Where you are' })).toHaveTextContent('L1 Commerce')

    // Back one level, then all the way back to L1.
    await user.click(within(panel).getByRole('button', { name: 'Back' }))
    expect(centre()).toHaveAccessibleName('structure Order and what is linked to it')
    await user.click(within(panel).getByRole('button', { name: 'Back to L1' }))
    expect(centre()).toHaveAccessibleName('L1 Commerce and what is linked to it')
    expect(within(panel).getByRole('button', { name: 'Back to L1' })).toBeDisabled()

    // The trail jumps to any level; a rule opens the objects it uses; keys work too.
    await user.click(within(centre()).getByRole('button', { name: 'L2 Ordering' }))
    await user.click(within(screen.getByRole('navigation', { name: 'Where you are' })).getByRole('button', { name: 'L1 Commerce' }))
    expect(centre()).toHaveAccessibleName('L1 Commerce and what is linked to it')
    within(centre()).getByRole('button', { name: 'L2 Ordering' }).focus()
    await user.keyboard('{Enter}')
    expect(centre()).toHaveAccessibleName('L2 Ordering and what is linked to it')
  })

  it('places items in rings and wraps long names', () => {
    expect(layout(3)).toHaveLength(3)
    expect(Math.round(Math.hypot(layout(3)[0].x, layout(3)[0].y))).toBe(215)
    const twelve = layout(12)
    expect(new Set(twelve.map((s: { ring: number }) => s.ring))).toEqual(new Set([0]))
    const many = layout(60)
    expect(many).toHaveLength(60)
    expect(new Set(many.map((s: { ring: number }) => s.ring)).size).toBeGreaterThan(1)
    expect(wrap('Merchant QR payments', 16, 3)).toEqual(['Merchant QR', 'payments'])
    expect(wrap('CreateQrCodeRequest', 16, 3)).toEqual(['CreateQrCode', 'Request'])
  })

  it('goes up from a field to the objects, endpoints and capabilities, to L1', async () => {
    const user = userEvent.setup()
    page('where-used')
    await user.type(screen.getByLabelText('Filter the first column'), 'curr')
    expect(within(column('Fields')).getAllByRole('button')).toHaveLength(1)
    await click(user, 'Fields', /currency/)
    await click(user, 'currency', /Money/)
    const money = column('Money')
    expect(within(money).getByRole('list', { name: 'Objects that hold it' })).toHaveTextContent('field total')
    expect(within(money).getByRole('list', { name: 'Endpoints using it' })).toHaveTextContent('request body, through Order.total')
    await click(user, 'Money', /createOrder/)
    await click(user, 'createOrder', /Checkout/)
    for (let level = 8; level > 1; level--) {
      await click(user, `L${level} ${chain[level - 1].name}`, new RegExp(chain[level - 2].name))
    }
    expect(within(column('L1 Commerce')).getByText(/the top of the map/)).toBeInTheDocument()
  })

  it('opens on the first project with capabilities, and has its own tabs', async () => {
    const user = userEvent.setup()
    const summary = { totals: {}, projects: [{ id: 'p0', name: 'Empty', capabilities: 0 }, { id: 'p1', name: 'Shop', capabilities: 8 }] }
    renderWithProviders(<Routes><Route path="/capability-map/:view?" element={<CapabilityMapPage />} /></Routes>, [
      [['projects'], [{ id: 'p0', name: 'Empty' }, { id: 'p1', name: 'Shop' }] as Project[]],
      [['reports', 'projects', 'all'], summary],
      [['reports', 'map', 'p1'], map],
    ], '/capability-map')
    expect(screen.getByRole('combobox', { name: 'Project on the map' })).toHaveTextContent('Shop')
    expect(screen.getByRole('tab', { name: 'Capability map' })).toHaveAttribute('aria-selected', 'true')
    expect(within(screen.getByRole('list', { name: 'L1 capabilities' })).getByRole('button', { name: /Commerce/ })).toBeInTheDocument()
    await user.click(screen.getByRole('tab', { name: 'Where used' }))
    expect(screen.getByRole('region', { name: 'Fields' })).toBeInTheDocument()
  })

  it('has a tip for every field', () => {
    page('radial')
    const labels = new Set<string>()
    document.querySelectorAll('.MuiFormControl-root').forEach((c) => {
      const found = fieldUnder(c.querySelector('input, [role="combobox"]') ?? c)
      if (found) labels.add(found.label)
    })
    expect(labels).toEqual(new Set(['Project on the map', 'Find an L1 capability']))
    expect([...labels].filter((l) => !fieldHelp(l))).toEqual([])
  })
})
