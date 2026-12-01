import type {
  Endpoint, EndpointRequest, Meta, Payload, PayloadRequest, PayloadUsage, Project, ProjectRequest,
  CodeView, DiagramsView, ErrorCode, Field, FieldDefinition, ErrorCodeRequest, ErrorLink, GenerationDiff, ImportResult, Rule, RuleChain, RuleRequest, Snapshot, SnapshotKind, SpecsView,
  Capability, CapabilityApi, CapabilityRequest, CapabilityImport, CapabilityImportItem, ImportNode, ReportData, ReportId, CapabilityMap, LibraryView, LibrarySelection, CopyResult,
} from './types'

/** What a new or changed item looks like a copy of. */
export interface Duplicate {
  field: string
  message: string
  existingId: string | null
  existingName: string | null
}

export interface FieldError {
  field: string
  message: string
}

/** A failed API call. {@code errors} holds per-field validation problems; {@code usages} a blocked payload delete. */
export class ApiError extends Error {
  readonly status: number
  readonly errors: FieldError[]
  readonly usages: PayloadUsage[]
  /** A save that looks like a copy of something already there (409): resend with allowDuplicate to save anyway. */
  readonly duplicates: Duplicate[]

  constructor(status: number, message: string, errors: FieldError[] = [], usages: PayloadUsage[] = [], duplicates: Duplicate[] = []) {
    super(message)
    this.status = status
    this.errors = errors
    this.usages = usages
    this.duplicates = duplicates
  }

  /** Messages for one field path, e.g. "fields[2].name" or "config.checks[0].value". */
  errorFor(field: string): string | undefined {
    const messages = this.errors.filter((e) => e.field === field).map((e) => e.message)
    return messages.length ? messages.join('; ') : undefined
  }

  /** Messages for a path and everything under it, e.g. all of "config.retry.*". */
  errorsUnder(prefix: string): FieldError[] {
    return this.errors.filter((e) => e.field === prefix || e.field.startsWith(prefix + '.') || e.field.startsWith(prefix + '['))
  }
}

async function request<T>(method: string, url: string, body?: unknown): Promise<T> {
  const response = await fetch(url, {
    method,
    headers: body === undefined ? { Accept: 'application/json' } : { Accept: 'application/json', 'Content-Type': 'application/json' },
    body: body === undefined ? undefined : JSON.stringify(body),
  })
  if (response.status === 204) {
    return undefined as T
  }
  const text = await response.text()
  const json = text ? JSON.parse(text) : undefined
  if (!response.ok) {
    throw new ApiError(response.status, json?.detail ?? `Request failed (${response.status})`, json?.errors ?? [], json?.usages ?? [], json?.duplicates ?? [])
  }
  return json as T
}

const p = (projectId: string) => `/api/projects/${projectId}`
/** ?allowDuplicate=true: the person saw the look-alike warning and saves anyway. */
const dup = (allow?: boolean) => (allow ? '?allowDuplicate=true' : '')

export const api = {
  /** The shared library: its project id, counts and where each item is used. */
  library: () => request<LibraryView>('GET', '/api/library'),
  /** Copies library items into a project (an object brings the objects it holds and its error codes). */
  useFromLibrary: (projectId: string, selection: LibrarySelection) => request<CopyResult>('POST', `${p(projectId)}/library/use`, selection),
  /** Adds project items to the shared library. */
  addToLibrary: (projectId: string, selection: LibrarySelection) => request<CopyResult>('POST', `${p(projectId)}/library/publish`, selection),
  /** One project's capabilities, endpoints, rules, objects and fields, linked. */
  capabilityMap: (projectId: string) => request<CapabilityMap>('GET', `/api/reports/map?projectId=${encodeURIComponent(projectId)}`),
  /** A report across every project, or one project. */
  report: <R extends ReportId>(report: R, projectId?: string) =>
    request<ReportData[R]>('GET', `/api/reports/${report}${projectId ? `?projectId=${encodeURIComponent(projectId)}` : ''}`),

  meta: () => request<Meta>('GET', '/api/meta'),

  projects: () => request<Project[]>('GET', '/api/projects'),
  project: (id: string) => request<Project>('GET', p(id)),
  createProject: (body: ProjectRequest) => request<Project>('POST', '/api/projects', body),
  updateProject: (id: string, body: ProjectRequest) => request<Project>('PUT', p(id), body),
  deleteProject: (id: string) => request<void>('DELETE', p(id)),
  createSampleProject: () => request<Project>('POST', '/api/projects/samples/order-service'),

  payloads: (projectId: string) => request<Payload[]>('GET', `${p(projectId)}/payloads`),
  createPayload: (projectId: string, body: PayloadRequest, allowDuplicate?: boolean) => request<Payload>('POST', `${p(projectId)}/payloads${dup(allowDuplicate)}`, body),
  updatePayload: (projectId: string, id: string, body: PayloadRequest, allowDuplicate?: boolean) =>
    request<Payload>('PUT', `${p(projectId)}/payloads/${id}${dup(allowDuplicate)}`, body),
  deletePayload: (projectId: string, id: string) => request<void>('DELETE', `${p(projectId)}/payloads/${id}`),
  duplicatePayload: (projectId: string, id: string, allowDuplicate?: boolean) => request<Payload>('POST', `${p(projectId)}/payloads/${id}/duplicate${dup(allowDuplicate)}`),
  payloadUsages: (projectId: string, id: string) => request<PayloadUsage[]>('GET', `${p(projectId)}/payloads/${id}/usages`),

  capabilityLevels: (projectId: string) => request<{ levels: string[] }>('GET', `${p(projectId)}/capability-levels`),
  setCapabilityLevels: (projectId: string, levels: string[]) =>
    request<{ levels: string[] }>('PUT', `${p(projectId)}/capability-levels`, { levels }),
  capabilities: (projectId: string) => request<Capability[]>('GET', `${p(projectId)}/capabilities`),
  createCapability: (projectId: string, body: CapabilityRequest) => request<Capability>('POST', `${p(projectId)}/capabilities`, body),
  updateCapability: (projectId: string, id: string, body: CapabilityRequest) =>
    request<Capability>('PUT', `${p(projectId)}/capabilities/${id}`, body),
  deleteCapability: (projectId: string, id: string) => request<void>('DELETE', `${p(projectId)}/capabilities/${id}`),
  capabilityApis: (projectId: string, id: string) => request<CapabilityApi[]>('GET', `${p(projectId)}/capabilities/${id}/apis`),
  setCapabilityApis: (projectId: string, id: string, ids: string[]) =>
    request<Capability>('PUT', `${p(projectId)}/capabilities/${id}/apis`, { ids }),
  capabilityImports: (projectId: string) => request<CapabilityImportItem[]>('GET', `${p(projectId)}/capability-imports`),
  uploadCapabilityImport: (projectId: string, fileName: string, content: string) =>
    request<CapabilityImport>('POST', `${p(projectId)}/capability-imports`, { fileName, content }),
  capabilityImport: (projectId: string, id: string) => request<CapabilityImport>('GET', `${p(projectId)}/capability-imports/${id}`),
  updateCapabilityImport: (projectId: string, id: string, targetParentId: string | null, nodes: ImportNode[]) =>
    request<CapabilityImport>('PUT', `${p(projectId)}/capability-imports/${id}`, { targetParentId, nodes }),
  applyCapabilityImport: (projectId: string, id: string) => request<CapabilityImport>('POST', `${p(projectId)}/capability-imports/${id}/apply`),
  discardCapabilityImport: (projectId: string, id: string) => request<void>('DELETE', `${p(projectId)}/capability-imports/${id}`),
  setEndpointCapabilities: (projectId: string, endpointId: string, ids: string[]) =>
    request<Capability[]>('PUT', `${p(projectId)}/endpoints/${endpointId}/capabilities`, { ids }),
  fieldDefinitions: (projectId: string) => request<FieldDefinition[]>('GET', `${p(projectId)}/field-definitions`),
  createFieldDefinition: (projectId: string, body: Field, allowDuplicate?: boolean) => request<FieldDefinition>('POST', `${p(projectId)}/field-definitions${dup(allowDuplicate)}`, body),
  updateFieldDefinition: (projectId: string, id: string, body: Field, allowDuplicate?: boolean) =>
    request<FieldDefinition>('PUT', `${p(projectId)}/field-definitions/${id}${dup(allowDuplicate)}`, body),
  deleteFieldDefinition: (projectId: string, id: string) => request<void>('DELETE', `${p(projectId)}/field-definitions/${id}`),
  errorCodes: (projectId: string) => request<ErrorCode[]>('GET', `${p(projectId)}/error-codes`),
  createErrorCode: (projectId: string, body: ErrorCodeRequest, allowDuplicate?: boolean) => request<ErrorCode>('POST', `${p(projectId)}/error-codes${dup(allowDuplicate)}`, body),
  updateErrorCode: (projectId: string, id: string, body: ErrorCodeRequest, allowDuplicate?: boolean) =>
    request<ErrorCode>('PUT', `${p(projectId)}/error-codes/${id}${dup(allowDuplicate)}`, body),
  deleteErrorCode: (projectId: string, id: string) => request<void>('DELETE', `${p(projectId)}/error-codes/${id}`),
  setErrorCodeLinks: (projectId: string, id: string, links: ErrorLink[]) =>
    request<ErrorCode>('PUT', `${p(projectId)}/error-codes/${id}/links`, { links }),

  endpoints: (projectId: string) => request<Endpoint[]>('GET', `${p(projectId)}/endpoints`),
  createEndpoint: (projectId: string, body: EndpointRequest) => request<Endpoint>('POST', `${p(projectId)}/endpoints`, body),
  updateEndpoint: (projectId: string, id: string, body: EndpointRequest) =>
    request<Endpoint>('PUT', `${p(projectId)}/endpoints/${id}`, body),
  deleteEndpoint: (projectId: string, id: string) => request<void>('DELETE', `${p(projectId)}/endpoints/${id}`),
  duplicateEndpoint: (projectId: string, id: string) => request<Endpoint>('POST', `${p(projectId)}/endpoints/${id}/duplicate`),

  ruleChain: (projectId: string, endpointId: string) =>
    request<RuleChain>('GET', `${p(projectId)}/endpoints/${endpointId}/rules`),
  createRule: (projectId: string, endpointId: string, body: RuleRequest, allowDuplicate?: boolean) =>
    request<Rule>('POST', `${p(projectId)}/endpoints/${endpointId}/rules${dup(allowDuplicate)}`, body),
  updateRule: (projectId: string, endpointId: string, ruleId: string, body: RuleRequest, allowDuplicate?: boolean) =>
    request<Rule>('PUT', `${p(projectId)}/endpoints/${endpointId}/rules/${ruleId}${dup(allowDuplicate)}`, body),
  deleteRule: (projectId: string, endpointId: string, ruleId: string) =>
    request<void>('DELETE', `${p(projectId)}/endpoints/${endpointId}/rules/${ruleId}`),
  reorderRules: (projectId: string, endpointId: string, ruleIds: string[]) =>
    request<RuleChain>('PUT', `${p(projectId)}/endpoints/${endpointId}/rules/order`, { ruleIds }),

  specs: (projectId: string) => request<SpecsView>('GET', `${p(projectId)}/specs`),
  code: (projectId: string) => request<CodeView>('GET', `${p(projectId)}/code`),
  diagrams: (projectId: string) => request<DiagramsView>('GET', `${p(projectId)}/diagrams`),

  importProject: (file: unknown, name?: string) =>
    request<ImportResult>('POST', `/api/projects/import${name ? `?name=${encodeURIComponent(name)}` : ''}`, file),
  importSpec: (documents: string[], name?: string, basePackage?: string) =>
    request<ImportResult>('POST', '/api/projects/import/spec', { documents, name: name || null, basePackage: basePackage || null }),

  snapshots: (projectId: string, kind: SnapshotKind) => request<Snapshot[]>('GET', `${p(projectId)}/generations?kind=${kind}`),
  takeSnapshot: (projectId: string, kind: SnapshotKind) => request<Snapshot>('POST', `${p(projectId)}/generations`, { kind }),
  diff: (projectId: string, snapshotId: string) => request<GenerationDiff>('GET', `${p(projectId)}/generations/${snapshotId}/diff`),
}

/** Download links (the browser saves the file; no fetch needed). */
export const downloads = {
  specFile: (projectId: string, file: string) => `${p(projectId)}/specs/${file}`,
  specsZip: (projectId: string) => `${p(projectId)}/generate/specs.zip`,
  codeZip: (projectId: string) => `${p(projectId)}/generate/code.zip`,
  diagramsZip: (projectId: string) => `${p(projectId)}/generate/diagrams.zip`,
  exportProject: (projectId: string) => `${p(projectId)}/export`,
  /** A diagram as a file: .mmd/.puml source, or PlantUML-rendered .svg/.png. */
  diagram: (projectId: string, id: string, format: string, inline = false) =>
    `${p(projectId)}/diagrams/${id}.${format}${inline ? '?download=false' : ''}`,
}
