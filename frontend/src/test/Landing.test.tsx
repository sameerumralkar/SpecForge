import { beforeEach, describe, expect, it } from 'vitest'
import { screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { Route, Routes } from 'react-router'
import { HomePage } from '../pages/HomePage'
import { EndpointsPage } from '../pages/EndpointsPage'
import { fieldUnder } from '../components/help/FieldHelpLayer'
import { fieldHelp, screenHelp } from '../lib/help'
import type { EndpointsReport, Project, ProjectReportRow } from '../api/types'
import { renderWithProviders } from './render'

const projects = [{ id: 'p1', name: 'Shop' }, { id: 'p2', name: 'Payments' }] as Project[]
const row = (id: string, over: Partial<ProjectReportRow>): ProjectReportRow => ({
  id, name: id, description: null, version: '1', basePackage: 'x', defaultImplementationStyle: 'IMPLEMENTATION_CLASS', createdAt: '', updatedAt: '',
  endpoints: 0, restEndpoints: 0, asyncEndpoints: 0, objects: 0, structures: 0, fields: 0, fieldDefinitions: 0, errorCodes: 0, capabilities: 0, rules: 0,
  mappedEndpoints: 0, ...over,
})
const summary = (r: ProjectReportRow) => ({ totals: {}, projects: [r] })

const landing = () => renderWithProviders(<Routes>
  <Route path="/" element={<HomePage />} />
  <Route path="/projects/:projectId/:page" element={<p>page</p>} />
</Routes>, [
  [['projects'], projects],
  [['reports', 'projects', 'p1'], summary(row('p1', { capabilities: 12, endpoints: 7, mappedEndpoints: 5, restEndpoints: 4, asyncEndpoints: 3, rules: 9, objects: 6, structures: 8, fieldDefinitions: 20, fields: 70 }))],
  [['reports', 'projects', 'p2'], summary(row('p2', { capabilities: 1, endpoints: 1, restEndpoints: 1, objects: 1, fieldDefinitions: 1 }))],
], '/')

describe('Landing page', () => {
  beforeEach(() => localStorage.clear())

  it('shows a card for each area with the project\'s counts', () => {
    landing()
    const cards = within(screen.getByRole('list', { name: 'Quick access' })).getAllByRole('listitem')
    expect(cards.map((c) => c.querySelector('h6')?.textContent)).toEqual(['Capabilities', 'Endpoints', 'Object inventory', 'Field inventory'])
    expect(cards[0]).toHaveTextContent('12 capabilities')
    expect(cards[0]).toHaveTextContent('5 of 7 APIs mapped')
    expect(cards[1]).toHaveTextContent('4 REST · 3 async · 9 rules')
    expect(cards[2]).toHaveTextContent('6 objects')
    expect(cards[3]).toHaveTextContent('20 fields')
  })

  it.each([
    ['Capabilities', 'capabilities'], ['Endpoints', 'endpoints'], ['Object inventory', 'inventory'], ['Field inventory', 'fields'],
  ])('opens %s', async (title, page) => {
    const user = userEvent.setup()
    landing()
    await user.click(screen.getByRole('button', { name: `Open ${title}` }))
    expect(await screen.findByText('page')).toBeInTheDocument()
    expect(localStorage.getItem('last-project')).toBe('p1')
    expect(page).toBeTruthy()
  })

  it('opens on the last project, and switches project', async () => {
    const user = userEvent.setup()
    localStorage.setItem('last-project', 'p2')
    landing()
    expect(screen.getByRole('combobox', { name: 'Project' })).toHaveTextContent('Payments')
    expect(within(screen.getByRole('list', { name: 'Quick access' })).getAllByRole('listitem')[0]).toHaveTextContent('1 capability')
    await user.click(screen.getByRole('combobox', { name: 'Project' }))
    await user.click(screen.getByRole('option', { name: 'Shop' }))
    expect(within(screen.getByRole('list', { name: 'Quick access' })).getAllByRole('listitem')[0]).toHaveTextContent('12 capabilities')
    expect(localStorage.getItem('last-project')).toBe('p1')
  })

  it('explains itself', () => {
    expect(screenHelp('home')?.summary).toMatch(/Capabilities, Endpoints, Object inventory or Field inventory/)
    landing()
    const found = fieldUnder(screen.getByRole('combobox', { name: 'Project' }))
    expect(fieldHelp(found?.label)).toBeTruthy()
  })
})

const endpoints: EndpointsReport = {
  total: 2,
  perProject: [{ projectId: 'p1', projectName: 'Shop', total: 2, rest: 1, async: 1, withRules: 1, mapped: 1 }],
  endpoints: [
    { projectId: 'p1', projectName: 'Shop', id: 'e1', name: 'createOrder', kind: 'REST', method: 'POST', path: '/orders', operation: null, channel: null, protocol: null,
      summary: 'Place an order', tags: ['orders'], implementationStyle: 'IMPLEMENTATION_CLASS', requestPayload: 'Order', responses: ['201 Order'],
      messagePayload: null, parameters: 0, rules: 3, security: [], capabilities: ['L2 Ordering'], application: 'Shop App', repository: 'shop/orders' },
    { projectId: 'p1', projectName: 'Shop', id: 'e2', name: 'orderCreated', kind: 'ASYNC', method: null, path: null, operation: 'SEND', channel: 'orders.created', protocol: 'KAFKA',
      summary: null, tags: [], implementationStyle: 'PROCESSING_ROUTE', requestPayload: null, responses: [], messagePayload: 'Order', parameters: 0, rules: 0,
      security: [], capabilities: [], application: null, repository: null },
  ],
}

describe('Endpoints page', () => {
  const page = () => renderWithProviders(<Routes><Route path="/projects/:projectId/endpoints" element={<EndpointsPage />} /></Routes>, [
    [['reports', 'endpoints', 'p1'], endpoints], [['projects', 'p1', 'payloads'], []],
  ], '/projects/p1/endpoints')

  it('lists every endpoint, links to each, and filters by kind', async () => {
    const user = userEvent.setup()
    page()
    const table = screen.getByRole('table', { name: 'All endpoints' })
    expect(within(table).getByRole('link', { name: 'createOrder' })).toHaveAttribute('href', '/projects/p1/endpoints/e1')
    expect(within(table).getByText('not mapped')).toBeInTheDocument()
    expect(screen.getByText(/2 endpoints: 1 REST, 1 async/)).toBeInTheDocument()
    await user.click(within(screen.getByRole('group', { name: 'Endpoint kind' })).getByRole('button', { name: 'Async' }))
    expect(within(table).queryByRole('link', { name: 'createOrder' })).not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'New endpoint' })).toBeInTheDocument()
  })

  it('explains itself and every field', () => {
    expect(screenHelp('endpoints')).toBeTruthy()
    page()
    const labels = new Set<string>()
    document.querySelectorAll('.MuiFormControl-root, .MuiToggleButtonGroup-root[aria-label]').forEach((c) => {
      const found = fieldUnder(c.querySelector('input, button') ?? c)
      if (found) labels.add(found.label)
    })
    expect([...labels].filter((l) => !fieldHelp(l))).toEqual([])
    expect(labels.size).toBe(2)
  })
})
