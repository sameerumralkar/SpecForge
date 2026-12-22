import type {
  Endpoint, EndpointRequest, Meta, Payload, PayloadRequest, PayloadUsage, Project, ProjectRequest,
  ReferenceData, ReferenceKind, ReferenceValue, ReferenceValueRequest, Me, SignInMethod, UserSource, FeatureInfo, Role, RoleRequest,
  AppUser, AppUserRequest, AuditEvent, Change, ChangeKind, ItemKind, ProjectVersions, VersionHistoryEntry, Flow, FlowRequest,
  DatabaseDesign, DbDialect, DbTable, DbView, TableDef, ViewDef,
  CodeView, DiagramsView, ErrorCode, ErrorCodeMapping, ErrorCodeProposal, Field, FieldDefinition, ErrorCodeRequest, ErrorLink, GenerationDiff, ImportResult, Rule, RuleChain, RuleRequest, Snapshot, SnapshotKind, SpecsView,
  EndpointDependencies, CodeLibrariesView, LogsView,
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
  /** Four-eyes approval (409): LIVE_PROJECT, CHANGE_OPEN, NOT_YOURS, SUBMITTED, STALE, NAME_TAKEN, OWN_CHANGE or STATE. */
  readonly code: string | null
  readonly changeId: string | null
  readonly projectId: string | null
  /** The server's id for the request (X-Request-Id): find it in Administration -> Logs. */
  requestId: string | null = null

  constructor(status: number, message: string, errors: FieldError[] = [], usages: PayloadUsage[] = [], duplicates: Duplicate[] = [],
    code: string | null = null, changeId: string | null = null, projectId: string | null = null) {
    super(message)
    this.status = status
    this.errors = errors
    this.usages = usages
    this.duplicates = duplicates
    this.code = code
    this.changeId = changeId
    this.projectId = projectId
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

/** The XSRF-TOKEN cookie the server hands out; changes send it back in the X-XSRF-TOKEN header. */
function xsrfToken(): string | null {
  const match = typeof document === 'undefined' ? null : document.cookie.match(/(?:^|; )XSRF-TOKEN=([^;]*)/)
  return match ? decodeURIComponent(match[1]) : null
}

/** Fired when the server says nobody is signed in (the session ended): the app shows the sign-in page. */
export const SIGNED_OUT_EVENT = 'specforge:signed-out'

export async function request<T>(method: string, url: string, body?: unknown): Promise<T> {
  const headers: Record<string, string> = { Accept: 'application/json' }
  if (body !== undefined) headers['Content-Type'] = 'application/json'
  const token = method === 'GET' ? null : xsrfToken()
  if (token) headers['X-XSRF-TOKEN'] = token
  const response = await fetch(url, {
    method,
    headers,
    credentials: 'same-origin',
    body: body === undefined ? undefined : JSON.stringify(body),
  })
  return handle<T>(response, url)
}

/** Sends a file as the request body (POST), e.g. a zip of a folder; the answer is JSON, as with {@link request}. */
export async function send<T>(url: string, file: Blob, contentType: string): Promise<T> {
  const headers: Record<string, string> = { Accept: 'application/json', 'Content-Type': contentType }
  const token = xsrfToken()
  if (token) headers['X-XSRF-TOKEN'] = token
  const response = await fetch(url, { method: 'POST', headers, credentials: 'same-origin', body: file })
  return handle<T>(response, url)
}

async function handle<T>(response: Response, url: string): Promise<T> {
  if (response.status === 204) {
    return undefined as T
  }
  const text = await response.text()
  let json: Record<string, unknown> | undefined
  try {
    json = text ? JSON.parse(text) : undefined
  } catch {
    json = undefined
  }
  if (!response.ok) {
    if (response.status === 401 && !url.startsWith('/api/auth/') && typeof window !== 'undefined') {
      window.dispatchEvent(new Event(SIGNED_OUT_EVENT))
    }
    const j = (json ?? {}) as Record<string, any> // eslint-disable-line @typescript-eslint/no-explicit-any
    const error = new ApiError(response.status, j.detail ?? `Request failed (${response.status})`, j.errors ?? [], j.usages ?? [], j.duplicates ?? [],
      j.code ?? null, j.changeId ?? null, j.projectId ?? null)
    error.requestId = j.requestId ?? response.headers?.get?.('X-Request-Id') ?? null
    throw error
  }
  return json as T
}

const p = (projectId: string) => `/api/projects/${projectId}`
/** ?allowDuplicate=true: the person saw the look-alike warning and saves anyway. */
const dup = (allow?: boolean) => (allow ? '?allowDuplicate=true' : '')

export const api = {
  // ---- sign-in
  me: () => request<Me>('GET', '/api/auth/me'),
  signInMethods: () => request<SignInMethod[]>('GET', '/api/auth/methods'),
  signIn: (username: string, password: string, source: UserSource) => request<Me>('POST', '/api/auth/login', { username, password, source }),
  signOut: () => request<void>('POST', '/api/auth/logout'),
  changePassword: (currentPassword: string, newPassword: string) => request<void>('POST', '/api/auth/password', { currentPassword, newPassword }),

  // ---- administration
  features: () => request<FeatureInfo[]>('GET', '/api/admin/features'),
  roles: () => request<Role[]>('GET', '/api/admin/roles'),
  createRole: (body: RoleRequest) => request<Role>('POST', '/api/admin/roles', body),
  updateRole: (id: string, body: RoleRequest) => request<Role>('PUT', `/api/admin/roles/${id}`, body),
  deleteRole: (id: string) => request<void>('DELETE', `/api/admin/roles/${id}`),
  users: () => request<AppUser[]>('GET', '/api/admin/users'),
  createUser: (body: AppUserRequest) => request<AppUser>('POST', '/api/admin/users', body),
  updateUser: (id: string, body: AppUserRequest) => request<AppUser>('PUT', `/api/admin/users/${id}`, body),
  unlockUser: (id: string) => request<AppUser>('POST', `/api/admin/users/${id}/unlock`),
  deleteUser: (id: string) => request<void>('DELETE', `/api/admin/users/${id}`),
  audit: (limit = 500) => request<AuditEvent[]>('GET', `/api/admin/audit?limit=${limit}`),

  // ---- reference data: Channel, Segment, Entity
  referenceData: () => request<ReferenceData>('GET', '/api/reference-data'),
  createReferenceValue: (kind: ReferenceKind, body: ReferenceValueRequest) =>
    request<ReferenceValue>('POST', `/api/reference-data/${kind.toLowerCase()}`, body),
  updateReferenceValue: (kind: ReferenceKind, id: string, body: ReferenceValueRequest) =>
    request<ReferenceValue>('PUT', `/api/reference-data/${kind.toLowerCase()}/${id}`, body),
  deleteReferenceValue: (kind: ReferenceKind, id: string) => request<void>('DELETE', `/api/reference-data/${kind.toLowerCase()}/${id}`),

  // ---- flows: journeys across APIs
  flows: (projectId: string) => request<Flow[]>('GET', `${p(projectId)}/flows`),
  createFlow: (projectId: string, body: FlowRequest) => request<Flow>('POST', `${p(projectId)}/flows`, body),
  flowFromCapability: (projectId: string, capabilityId: string) => request<Flow>('POST', `${p(projectId)}/flows/from-capability`, { capabilityId }),
  updateFlow: (projectId: string, id: string, body: FlowRequest) => request<Flow>('PUT', `${p(projectId)}/flows/${id}`, body),
  deleteFlow: (projectId: string, id: string) => request<void>('DELETE', `${p(projectId)}/flows/${id}`),

  // ---- database design
  database: (projectId: string) => request<DatabaseDesign>('GET', `${p(projectId)}/database`),
  setDbDialect: (projectId: string, dialect: DbDialect) => request<DatabaseDesign>('PUT', `${p(projectId)}/database/dialect`, { dialect }),
  persistedObjects: (projectId: string) => request<string[]>('GET', `${p(projectId)}/database/persisted-objects`),
  tablesFromObjects: (projectId: string, objects: string[]) =>
    request<{ created: string[]; skipped: string[]; database: DatabaseDesign }>('POST', `${p(projectId)}/database/from-objects`, { objects }),
  createTable: (projectId: string, body: TableDef) => request<DbTable>('POST', `${p(projectId)}/database/tables`, body),
  updateTable: (projectId: string, id: string, body: TableDef) => request<DbTable>('PUT', `${p(projectId)}/database/tables/${id}`, body),
  deleteTable: (projectId: string, id: string) => request<void>('DELETE', `${p(projectId)}/database/tables/${id}`),
  createView: (projectId: string, body: ViewDef) => request<DbView>('POST', `${p(projectId)}/database/views`, body),
  updateView: (projectId: string, id: string, body: ViewDef) => request<DbView>('PUT', `${p(projectId)}/database/views/${id}`, body),
  deleteView: (projectId: string, id: string) => request<void>('DELETE', `${p(projectId)}/database/views/${id}`),
  ddl: async (projectId: string, dialect: DbDialect) => {
    const response = await fetch(`${p(projectId)}/database/ddl?dialect=${dialect}`, { credentials: 'same-origin' })
    if (!response.ok) throw new ApiError(response.status, `Request failed (${response.status})`)
    return response.text()
  },

  // ---- item versions
  versions: (projectId: string) => request<ProjectVersions>('GET', `${p(projectId)}/versions`),
  versionHistory: (projectId: string, kind: ItemKind, key: string) =>
    request<VersionHistoryEntry[]>('GET', `${p(projectId)}/versions/${kind.toLowerCase().replace('_', '-')}/history?key=${encodeURIComponent(key)}`),

  // ---- four-eyes approval
  changes: (scope: 'open' | 'all' = 'open') => request<Change[]>('GET', `/api/changes?scope=${scope}`),
  change: (id: string) => request<Change>('GET', `/api/changes/${id}`),
  startChange: (projectId: string, kind: ChangeKind, title?: string, description?: string) =>
    request<Change>('POST', '/api/changes', { projectId, kind, title: title || null, description: description || null }),
  updateChange: (id: string, title: string, description: string) => request<Change>('PUT', `/api/changes/${id}`, { title, description }),
  submitChange: (id: string, title?: string, description?: string) =>
    request<Change>('POST', `/api/changes/${id}/submit`, { title: title ?? null, description: description ?? null }),
  withdrawChange: (id: string) => request<Change>('POST', `/api/changes/${id}/withdraw`),
  cancelChange: (id: string) => request<Change>('POST', `/api/changes/${id}/cancel`),
  approveChange: (id: string, comment?: string) => request<Change>('POST', `/api/changes/${id}/approve`, { comment: comment || null }),
  rejectChange: (id: string, comment: string) => request<Change>('POST', `/api/changes/${id}/reject`, { comment }),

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
  proposeErrorCodes: (projectId: string, field: Field) => request<ErrorCodeProposal>('POST', `${p(projectId)}/error-codes/propose`, field),
  errorCodeMapping: (projectId: string) => request<ErrorCodeMapping>('GET', `${p(projectId)}/error-codes/mapping`),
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

  // ---- the server's log
  logs: (filter: { level?: string; text?: string; requestId?: string; limit?: number }) => {
    const q = new URLSearchParams()
    Object.entries(filter).forEach(([k, v]) => { if (v !== undefined && v !== '') q.set(k, String(v)) })
    return request<LogsView>('GET', `/api/admin/logs${q.size ? `?${q}` : ''}`)
  },
  setLogLevel: (level: 'INFO' | 'DEBUG' | 'TRACE') => request<{ level: string }>('PUT', '/api/admin/logs/level', { level }),

  // ---- what an endpoint depends on, and the libraries of the generated code
  dependencies: (projectId: string, endpointId: string) =>
    request<EndpointDependencies>('GET', `${p(projectId)}/endpoints/${endpointId}/dependencies`),
  addErrorResponses: (projectId: string, endpointId: string) =>
    request<{ added: string[] }>('POST', `${p(projectId)}/endpoints/${endpointId}/dependencies/error-responses`),
  codeLibraries: (projectId: string) => request<CodeLibrariesView>('GET', `${p(projectId)}/code-libraries`),
  setCodeLibraries: (projectId: string, libraries: string[]) =>
    request<CodeLibrariesView>('PUT', `${p(projectId)}/code-libraries`, { libraries }),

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
  /** The server's current log file. */
  logFile: () => '/api/admin/logs/file',
  /** One endpoint with everything it depends on: spec, self-contained schemas, dependencies and (with code) its own project. */
  endpointBundle: (projectId: string, endpointId: string, code = true) =>
    `${p(projectId)}/generate/endpoints/${endpointId}/bundle.zip${code ? '' : '?code=false'}`,
  /** The database design as DDL for one database (.sql). */
  ddl: (projectId: string, dialect: string) => `${p(projectId)}/database/ddl?dialect=${dialect}&download=true`,
  /** A diagram as a file: .mmd/.puml source, or PlantUML-rendered .svg/.png. */
  diagram: (projectId: string, id: string, format: string, inline = false) =>
    `${p(projectId)}/diagrams/${id}.${format}${inline ? '?download=false' : ''}`,
}
