import { beforeEach, describe, expect, it, vi } from 'vitest'
import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { api, ApiError } from '../api/client'
import type { CodeLibrariesView, Endpoint, EndpointDependencies, Payload, RuleRequest } from '../api/types'
import { DependenciesPanel } from '../components/dependencies/DependenciesPanel'
import { LibrariesDialog } from '../components/dependencies/LibrariesDialog'
import { RuleDialog } from '../editors/rules/RuleDialog'
import type { RuleFormContext } from '../editors/rules/inputs'
import { defaultConfig } from '../lib/rules'
import { META, renderWithProviders } from './render'

const DEPS: EndpointDependencies = {
  endpointId: 'e1', endpointName: 'createOrder',
  objects: [
    { id: 'p1', name: 'CreateOrderRequest', role: 'STRUCTURE', fromLibrary: false, fieldCount: 4, usedAs: ['request body'] },
    { id: 'p2', name: 'OrderItem', role: 'OBJECT', fromLibrary: true, fieldCount: 3, usedAs: ['inside CreateOrderRequest (items)'] },
  ],
  errorCodes: [{ id: 'c1', code: 'ORD-001', status: 422, message: 'Too many items', usedAs: ['field CreateOrderRequest.items'] }],
  services: [{ step: 'Enrich customer', serviceName: 'customer-service', httpMethod: 'POST', url: '/customers/lookup', endpointId: 'e2',
    endpointName: 'lookupCustomer', requestObject: 'CustomerLookup', responseObject: 'Customer', targetField: 'customer',
    clientClass: 'CustomerServiceClient' }],
  libraries: [{ coordinates: 'org.springframework.boot:spring-boot-starter-validation', reason: 'Jakarta Validation of requests' }],
  missingErrorStatuses: ['422'],
  codeReady: true,
  issues: [{ severity: 'WARNING', message: 'Its error codes can answer 422, which the responses do not list.', fix: 'error-responses' }],
}

const LIBS: CodeLibrariesView = {
  chosen: ['actuator'],
  catalog: [
    { key: 'cache', label: 'Cache downstream lookups', description: 'Caffeine cache', dependencies: [
      { groupId: 'org.springframework.boot', artifactId: 'spring-boot-starter-cache', version: null, scope: null }] },
    { key: 'actuator', label: 'Actuator', description: 'Health', dependencies: [
      { groupId: 'org.springframework.boot', artifactId: 'spring-boot-starter-actuator', version: null, scope: null }] },
  ],
  required: [{ coordinates: 'org.springframework.boot:spring-boot-starter-webmvc', reason: 'REST controllers' }],
}

const panel = (dirty = false, onChanged = vi.fn().mockResolvedValue(undefined)) => renderWithProviders(
  <DependenciesPanel projectId="p" endpointId="e1" endpointDirty={dirty} onEndpointChanged={onChanged} />,
  [[['projects', 'p', 'endpoints', 'e1', 'dependencies'], DEPS], [['projects', 'p', 'code-libraries'], LIBS]])

describe('Endpoint dependencies', () => {
  beforeEach(() => {
    vi.restoreAllMocks()
    vi.spyOn(api, 'dependencies').mockResolvedValue(DEPS)
    vi.spyOn(api, 'codeLibraries').mockResolvedValue(LIBS)
  })

  it('lists the objects, error codes, services and libraries, and downloads the bundle', async () => {
    const user = userEvent.setup()
    panel()
    const objects = screen.getByRole('region', { name: 'Objects' })
    expect(within(objects).getByRole('link', { name: 'OrderItem' })).toHaveAttribute('href', '/projects/p/payloads/p2')
    expect(within(objects).getByText('inside CreateOrderRequest (items)')).toBeInTheDocument()
    expect(within(objects).getByText('library')).toBeInTheDocument()
    expect(within(screen.getByRole('region', { name: 'Error codes' })).getByText('Too many items')).toBeInTheDocument()
    const services = screen.getByRole('region', { name: 'Services it calls' })
    expect(within(services).getByRole('link', { name: 'lookupCustomer' })).toHaveAttribute('href', '/projects/p/endpoints/e2/dependencies')
    expect(within(services).getByText('CustomerLookup')).toBeInTheDocument()
    expect(within(services).getByText('CustomerServiceClient')).toBeInTheDocument()
    expect(within(screen.getByRole('region', { name: 'Libraries of its code' })).getByText(/starter-validation/)).toBeInTheDocument()

    const download = screen.getByRole('link', { name: 'Download with dependencies' })
    expect(download).toHaveAttribute('href', '/api/projects/p/generate/endpoints/e1/bundle.zip')
    await user.click(screen.getByLabelText('Include code'))
    expect(download).toHaveAttribute('href', '/api/projects/p/generate/endpoints/e1/bundle.zip?code=false')
  })

  it('adds the missing error responses, then reloads the endpoint', async () => {
    const user = userEvent.setup()
    const add = vi.spyOn(api, 'addErrorResponses').mockResolvedValue({ added: ['422'] })
    const onChanged = vi.fn().mockResolvedValue(undefined)
    panel(false, onChanged)
    await user.click(screen.getByRole('button', { name: 'Add the responses' }))
    await waitFor(() => expect(add).toHaveBeenCalledWith('p', 'e1'))
    expect(onChanged).toHaveBeenCalled()
  })

  it('does not add responses over unsaved changes to the endpoint', () => {
    panel(true)
    expect(screen.getByRole('button', { name: 'Add the responses' })).toBeDisabled()
  })

  it('chooses libraries and adds others by Maven coordinates', async () => {
    const user = userEvent.setup()
    const set = vi.spyOn(api, 'setCodeLibraries')
      .mockRejectedValueOnce(new ApiError(400, 'Bad', [{ field: 'libraries[2]', message: 'write Maven coordinates as group:artifact' }]))
      .mockResolvedValueOnce({ ...LIBS, chosen: ['actuator', 'cache', 'org.apache.commons:commons-lang3:3.17.0'] })
    const onClose = vi.fn()
    renderWithProviders(<LibrariesDialog projectId="p" open onClose={onClose} />, [[['projects', 'p', 'code-libraries'], LIBS]])
    expect(screen.getByRole('checkbox', { name: /Actuator/ })).toBeChecked()
    expect(screen.getByText(/spring-boot-starter-webmvc/)).toBeInTheDocument()
    await user.click(screen.getByRole('checkbox', { name: /Cache downstream lookups/ }))
    await user.type(screen.getByLabelText(/Other libraries/), 'oops')
    await user.click(screen.getByRole('button', { name: 'Save' }))
    expect(set).toHaveBeenLastCalledWith('p', ['actuator', 'cache', 'oops'])
    expect(await screen.findByText(/oops: write Maven coordinates/)).toBeInTheDocument()

    await user.clear(screen.getByLabelText(/Other libraries/))
    await user.type(screen.getByLabelText(/Other libraries/), 'org.apache.commons:commons-lang3:3.17.0')
    await user.click(screen.getByRole('button', { name: 'Save' }))
    expect(set).toHaveBeenLastCalledWith('p', ['actuator', 'cache', 'org.apache.commons:commons-lang3:3.17.0'])
    await waitFor(() => expect(onClose).toHaveBeenCalled())
  })
})

describe('Enrich step linked to an API', () => {
  const order = { id: 'o', projectId: 'p', name: 'Order', role: 'STRUCTURE', fields: [{ name: 'customer', type: 'OBJECT', refPayloadId: 'c', required: false, enumValues: [] }] } as Payload
  const customer = { id: 'c', projectId: 'p', name: 'Customer', role: 'OBJECT', fields: [] } as Payload
  const lookup = { id: 'l', projectId: 'p', name: 'CustomerLookup', role: 'STRUCTURE', fields: [] } as Payload
  const lookupApi = {
    id: 'e2', projectId: 'p', kind: 'REST', name: 'lookupCustomer', httpMethod: 'POST', path: '/customers/lookup', requestPayloadId: 'l',
    responses: [{ statusCode: '200', payloadId: 'c', payloadName: 'Customer' }], tags: [], parameters: [], security: [],
  } as unknown as Endpoint
  const ctx: RuleFormContext = { payloads: [order, customer, lookup], current: order, otherRules: [], parameters: [], meta: META, apis: [lookupApi] }

  it('takes the method, path and objects from the API, and saves the link', async () => {
    const user = userEvent.setup()
    const onSubmit = vi.fn<(r: RuleRequest) => Promise<void>>().mockResolvedValue()
    renderWithProviders(<RuleDialog open title="Add rule" ctx={ctx} onSubmit={onSubmit} onClose={() => {}}
      initial={{ type: 'ENRICH', name: 'Enrich customer', condition: '', config: { ...defaultConfig('ENRICH'), serviceName: 'customer-service', url: '/old' } }} />)

    await user.click(screen.getByRole('combobox', { name: 'API being called' }))
    await user.click(within(screen.getByRole('listbox')).getByRole('option', { name: 'lookupCustomer — POST /customers/lookup' }))
    expect(screen.getByRole('combobox', { name: 'Method' })).toHaveTextContent('POST')
    expect(screen.getByLabelText('URL (optional)')).toHaveValue('')
    expect(screen.getByRole('combobox', { name: 'Request object (sent)' })).toHaveTextContent("The API's request (CustomerLookup)")
    expect(screen.getByRole('combobox', { name: 'Response object' })).toHaveTextContent("The API's response (Customer)")
    await user.click(screen.getByRole('button', { name: 'Save rule' }))
    const sent = onSubmit.mock.calls[0][0]
    expect(sent.config).toMatchObject({ serviceName: 'customer-service', endpointId: 'e2', httpMethod: 'POST' })
    expect(sent.config.url ?? null).toBeNull()
  })
})
