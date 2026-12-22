// Mirrors the backend's API records (dev.specbuilder.api.dto).

export type ImplementationStyle = 'IMPLEMENTATION_CLASS' | 'PROCESSING_ROUTE'
export type EndpointKind = 'REST' | 'ASYNC'
export type HttpMethod = 'GET' | 'POST' | 'PUT' | 'PATCH' | 'DELETE' | 'HEAD' | 'OPTIONS'
export type ParameterLocation = 'PATH' | 'QUERY' | 'HEADER'
export type AsyncOperation = 'SEND' | 'RECEIVE'
export type MessagingProtocol = 'KAFKA' | 'JMS' | 'AMQP'
export type SecurityScheme = 'BEARER_JWT' | 'API_KEY' | 'BASIC' | 'OAUTH2'
export type FieldType =
  | 'STRING' | 'INTEGER' | 'LONG' | 'NUMBER' | 'DECIMAL' | 'BOOLEAN'
  | 'DATE' | 'DATE_TIME' | 'UUID' | 'OBJECT' | 'ARRAY'
export type RuleType =
  | 'VALIDATE' | 'TRANSFORM' | 'ENRICH' | 'CONDITIONAL_ROUTE'
  | 'PERSIST' | 'PUBLISH_EVENT' | 'SPLIT_AGGREGATE' | 'ERROR_HANDLING'

export interface ProjectRequest {
  name: string
  basePackage: string
  version: string
  description?: string | null
  defaultImplementationStyle: ImplementationStyle
  allowCircularReferences: boolean
  /** Added to every generated value class's name: "VO" gives OrderVO. Empty or null for none. */
  dtoSuffix?: string | null
  /** The value classes' package, under the base package ("dto" by default). */
  dtoPackage?: string
  /** CLASS: classes with getters and setters; RECORD: Java records. */
  dtoStyle?: DtoStyle
}

export type DtoStyle = 'CLASS' | 'RECORD'

export interface Project extends ProjectRequest {
  id: string
  /** The shared library: holds only the shared inventories. */
  library?: boolean
  /** A working copy under four-eyes approval (of {@code draftOf}, or a new project when that is null). */
  draft?: boolean
  draftOf?: string | null
  /** The change open on this project, or this working copy's change. */
  openChange?: OpenChange | null
  payloadCount: number
  endpointCount: number
  createdAt: string
  updatedAt: string
}

export interface Field {
  name: string
  type: FieldType | null
  itemType?: FieldType | null
  refPayloadId?: string | null
  refPayloadName?: string | null
  required: boolean
  format?: string | null
  description?: string | null
  example?: string | null
  minLength?: number | null
  maxLength?: number | null
  minimum?: number | null
  maximum?: number | null
  pattern?: string | null
  enumValues: string[]
  /** Ids of the error codes this field can fail with; the first is the one checks on it use. Left out: kept as they are. */
  errorCodeIds?: string[]
  /** The error code of each basic validation rule the field has, wherever it is used. Left out: kept as they are. */
  constraintErrorCodeIds?: Partial<Record<FieldConstraint, string>>
  /** A display name (English) beside the technical name. Left out: kept; empty: cleared. */
  label?: string | null
  /** The label and description in other languages: { th: { label: '…', description: '…' } }. Left out: kept. */
  translations?: Record<string, Record<string, string>> | null
}

/** A field's basic validation rules, each of which can have its own error code. */
export type FieldConstraint = 'REQUIRED' | 'MIN_LENGTH' | 'MAX_LENGTH' | 'PATTERN' | 'MINIMUM' | 'MAXIMUM' | 'ALLOWED_VALUES' | 'FORMAT'

/** The rules a field has, in order (a code for a rule it doesn't have is never used). */
export function fieldConstraints(f: Pick<Field, 'required' | 'minLength' | 'maxLength' | 'pattern' | 'minimum' | 'maximum' | 'enumValues' | 'format'>): FieldConstraint[] {
  const out: FieldConstraint[] = []
  if (f.required) out.push('REQUIRED')
  if (f.minLength != null) out.push('MIN_LENGTH')
  if (f.maxLength != null) out.push('MAX_LENGTH')
  if (f.pattern) out.push('PATTERN')
  if (f.minimum != null) out.push('MINIMUM')
  if (f.maximum != null) out.push('MAXIMUM')
  if (f.enumValues?.length) out.push('ALLOWED_VALUES')
  if (f.format) out.push('FORMAT')
  return out
}

export const CONSTRAINT_LABEL: Record<FieldConstraint, string> = {
  REQUIRED: 'Required', MIN_LENGTH: 'Too short', MAX_LENGTH: 'Too long', PATTERN: 'Pattern', MINIMUM: 'Below minimum', MAXIMUM: 'Above maximum',
  ALLOWED_VALUES: 'Not an allowed value', FORMAT: 'Format',
}

/** Codes proposed for a field's rules: one per rule (existing ones kept), and which were created or reused. */
export interface ErrorCodeProposal {
  codes: Partial<Record<FieldConstraint, ErrorCode>>
  created: string[]
  reused: string[]
}

/** One line of the error code mapping: an API, a code as it answers with it (Application + Repository + Error code), and why. */
export interface ErrorCodeMappingRow {
  endpointId: string
  endpoint: string
  method: string
  path: string | null
  application: string | null
  repository: string | null
  fullCode: string
  codeId: string
  code: string
  message: string
  status: number
  category: string
  source: 'RULE' | 'CHECK' | 'FIELD_CONSTRAINT' | 'FIELD'
  object: string | null
  field: string | null
  constraint: FieldConstraint | null
  rule: string | null
  check: number | null
  detail: string
}

export interface ErrorCodeMapping {
  rows: ErrorCodeMappingRow[]
  problems: string[]
}

/** OBJECT: a reusable building block in the object inventory. STRUCTURE: a request, response, message or working body. */
export type PayloadRole = 'OBJECT' | 'STRUCTURE'

export interface PayloadRequest {
  name: string
  description?: string | null
  example?: string | null
  fields: Field[]
  /** Left out: a new payload is a STRUCTURE, an updated one keeps its role. */
  role?: PayloadRole
}

export interface Payload extends PayloadRequest {
  /** The shared library item this was copied from or added to. */
  libraryId?: string | null
  id: string
  projectId: string
  role: PayloadRole
}

export interface PayloadUsage {
  kind: 'PAYLOAD_FIELD' | 'REQUEST_BODY' | 'RESPONSE_BODY' | 'MESSAGE' | 'RULE'
  ownerId: string
  ownerName: string
  detail: string
}

export interface Parameter {
  name: string
  location: ParameterLocation
  type: FieldType
  required: boolean
  description?: string | null
}

export interface ResponseDef {
  statusCode: string
  description?: string | null
  payloadId?: string | null
  payloadName?: string | null
}

export interface EndpointRequest {
  kind: EndpointKind
  name: string
  summary?: string | null
  description?: string | null
  tags: string[]
  implementationStyle?: ImplementationStyle | null
  parameters: Parameter[]
  httpMethod?: HttpMethod | null
  path?: string | null
  requestPayloadId?: string | null
  responses: ResponseDef[]
  security: SecurityScheme[]
  channel?: string | null
  operation?: AsyncOperation | null
  protocol?: MessagingProtocol | null
  messagePayloadId?: string | null
  /** Codes from the admin lists. Left out on a change: kept; an empty string clears them. */
  application?: string | null
  repository?: string | null
}

export interface Endpoint extends EndpointRequest {
  id: string
  projectId: string
  effectiveImplementationStyle: ImplementationStyle
  requestPayloadName?: string | null
  messagePayloadName?: string | null
  ruleCount: number
  application?: string | null
  repository?: string | null
}

export type RuleConfig = Record<string, unknown>

export interface RuleRequest {
  type: RuleType
  name: string
  condition?: string | null
  config: RuleConfig
  position?: number
  /** Error codes the step can fail with. Left out on an update: kept as they are. */
  errorCodeIds?: string[]
}

export interface Rule {
  id: string
  endpointId: string
  position: number
  type: RuleType
  typeLabel: string
  name: string
  condition?: string | null
  config: RuleConfig
  summary: string
  errorCodeIds: string[]
}

export type ErrorCategory =
  | 'VALIDATION' | 'BUSINESS' | 'NOT_FOUND' | 'CONFLICT' | 'SECURITY'
  | 'DOWNSTREAM' | 'TIMEOUT' | 'PERSISTENCE' | 'MESSAGING' | 'TECHNICAL'

export interface ErrorCodeRequest {
  code: string
  message: string
  /** Left out: the category's default status. */
  httpStatus?: number | null
  category: ErrorCategory
  description?: string | null
  /** The message and description in other languages: { th: { message: '…', description: '…' } }. Left out: kept. */
  translations?: Record<string, Record<string, string>> | null
}

/** Where a code is used. CHECK links (a Validate check that picks the code) are read-only here. */
export interface ErrorLink {
  kind: 'FIELD' | 'RULE' | 'CHECK' | 'CONSTRAINT'
  payloadId?: string | null
  payloadName?: string | null
  field?: string | null
  endpointId?: string | null
  endpointName?: string | null
  ruleId?: string | null
  ruleName?: string | null
  ruleType?: RuleType | null
  detail?: string | null
}

/** An entry of the field inventory: a plain field to copy into payloads. */
export interface FieldDefinition {
  /** The shared library item this was copied from or added to. */
  libraryId?: string | null
  id: string
  projectId: string
  field: Field
  /** Payload fields with the same name, "Money.currency". */
  usedIn: string[]
  /** The approved canonical field version this entry was copied from, if it is such a copy. */
  canonical?: CanonicalFieldLink | null
}

export interface CanonicalFieldLink {
  fieldId: string
  name: string | null
  version: number
  /** The canonical field's approved version now. */
  latestVersion: number | null
  /** Changed in the project since it was copied. */
  modified: boolean
}

export interface ErrorCode extends ErrorCodeRequest {
  /** The shared library item this was copied from or added to. */
  libraryId?: string | null
  id: string
  projectId: string
  /** The effective status: httpStatus, or the category's default. */
  status: number
  links: ErrorLink[]
}

export interface RuleWarning {
  ruleId: string
  ruleName: string
  message: string
}

export interface RuleChain {
  endpointId: string
  endpointName: string
  effectiveImplementationStyle: ImplementationStyle
  inputPayloadId?: string | null
  inputPayloadName?: string | null
  rules: Rule[]
  summary: string[]
  warnings: RuleWarning[]
}

export interface Meta {
  fieldTypes: FieldType[]
  httpMethods: HttpMethod[]
  parameterLocations: ParameterLocation[]
  asyncOperations: AsyncOperation[]
  protocols: MessagingProtocol[]
  securitySchemes: SecurityScheme[]
  implementationStyles: ImplementationStyle[]
  payloadRoles?: PayloadRole[]
  ruleTypes: { type: RuleType; label: string }[]
  validateCheckKinds: string[]
  enrichModes: string[]
  persistOperations: string[]
  aggregations: string[]
  errorCategories: string[]
  fallbackTypes: string[]
  errorCodeCategories?: { category: ErrorCategory; defaultStatus: number; description: string }[]
  expressionFunctions: { name: string; example: string; description: string }[]
}

export interface Problem {
  severity: 'ERROR' | 'WARNING' | 'INFO'
  source: string
  location: string
  message: string
}

export interface SpecView {
  id: 'openapi' | 'asyncapi'
  present: boolean
  yaml?: string | null
  json?: string | null
  valid: boolean
  problems: Problem[]
}

export interface SpecsView {
  openapi: SpecView
  asyncapi: SpecView
}

export interface CodeFile {
  path: string
  language: string
  content: string
}

export interface CodeView {
  target: string
  ready: boolean
  files: CodeFile[]
  endpointFiles: Record<string, string>
  problems: Problem[]
}

export type DiagramKind = 'CLASS' | 'OVERVIEW' | 'SEQUENCE' | 'FLOW' | 'ER'

export interface Diagram {
  id: string
  kind: DiagramKind
  title: string
  endpointName?: string | null
  mermaid: string
  plantuml: string
}

export interface DiagramsView {
  diagrams: Diagram[]
  problems: Problem[]
}

export interface ImportResult {
  project: Project
  warnings: string[]
}

export type SnapshotKind = 'CODE' | 'SPECS'

export interface Snapshot {
  id: string
  kind: SnapshotKind
  reason: 'DOWNLOAD' | 'MANUAL'
  createdAt: string
  fileCount: number
}

export type ChangeStatus = 'ADDED' | 'REMOVED' | 'CHANGED' | 'UNCHANGED'

export interface FileChange {
  path: string
  status: ChangeStatus
  before?: string | null
  after?: string | null
}

export interface GenerationDiff {
  baseline: Snapshot
  files: FileChange[]
}

// ---------------------------------------------------------------- functional capabilities (L1 to L8)

export interface Capability {
  id: string
  projectId: string
  parentId: string | null
  level: number
  levelName: string
  position: number
  name: string
  code: string | null
  description: string | null
  /** Names from the L1 capability down to this one. */
  path: string[]
  /** APIs linked to this capability itself. */
  endpointIds: string[]
  /** Its API inventory: its own APIs plus everything linked below it. */
  apiCount: number
  childCount: number
  /** Classification: codes from the admin-managed lists. */
  channels?: string[]
  segments?: string[]
  entities?: string[]
}

export interface CapabilityRequest {
  name: string
  code?: string | null
  description?: string | null
  parentId?: string | null
  position?: number | null
  /** Left out: kept as they are. */
  channels?: string[]
  segments?: string[]
  entities?: string[]
}

export interface CapabilityApi {
  endpointId: string
  name: string
  kind: EndpointKind
  httpMethod: HttpMethod | null
  path: string | null
  channel: string | null
  operation: AsyncOperation | null
  summary: string | null
  direct: boolean
  via: { capabilityId: string; name: string; level: number }[]
}

// ---------------------------------------------------------------- capability imports

export type ImportResolution = 'CREATE' | 'MERGE' | 'SKIP'
export type FindingSeverity = 'ERROR' | 'DUPLICATE' | 'OVERLAP' | 'WARNING' | 'INFO'
export type FindingType = 'MATCH' | 'SAME_CODE' | 'SIMILAR_NAME' | 'CONTAINED_NAME' | 'SIMILAR_DESCRIPTION' | 'API_ALREADY_LINKED'
  | 'DUPLICATE_IN_FILE' | 'TOO_DEEP' | 'UNKNOWN_API' | 'MERGE_TARGET_MISSING'

/** One capability of an import draft, as stored. */
export interface ImportNode {
  key: string
  parentKey: string | null
  name: string
  code: string | null
  description: string | null
  apis: string[]
  resolution: ImportResolution
  mergeTargetId: string | null
  sourceRow: number | null
  channels?: string[]
  segments?: string[]
  entities?: string[]
}

export interface ImportFinding {
  type: FindingType
  severity: FindingSeverity
  message: string
  existingId: string | null
  existingPath: string | null
  existingLevel: number | null
  otherKey: string | null
  score: number | null
}

export interface ImportNodeView extends ImportNode {
  level: number
  path: string[]
  mergeTargetPath: string | null
  findings: ImportFinding[]
}

export interface CapabilityImport {
  id: string
  projectId: string
  fileName: string
  format: string
  sheet: string | null
  status: 'DRAFT' | 'APPLIED' | 'DISCARDED'
  targetParentId: string | null
  targetParentPath: string | null
  warnings: string[]
  nodes: ImportNodeView[]
  summary: { total: number; create: number; merge: number; skip: number; matches: number; duplicates: number; overlaps: number; errors: number }
  result: { created: number; merged: number; skipped: number; apisLinked: number } | null
  createdAt: string
  updatedAt: string
}

export interface CapabilityImportItem {
  id: string
  fileName: string
  format: string
  status: CapabilityImport['status']
  total: number
  createdAt: string
  updatedAt: string
}

// ---- Reports ----

export type ReportId = 'projects' | 'endpoints' | 'objects' | 'fields'

export interface ProjectTotals {
  projects: number; endpoints: number; restEndpoints: number; asyncEndpoints: number; objects: number; structures: number
  fields: number; fieldDefinitions: number; errorCodes: number; capabilities: number; rules: number
}

export interface ProjectReportRow {
  id: string; name: string; description: string | null; version: string; basePackage: string; defaultImplementationStyle: string
  createdAt: string; updatedAt: string; endpoints: number; restEndpoints: number; asyncEndpoints: number; objects: number
  structures: number; fields: number; fieldDefinitions: number; errorCodes: number; capabilities: number; rules: number
  mappedEndpoints: number
}

export interface ProjectsReport { totals: ProjectTotals; projects: ProjectReportRow[] }

export interface ProjectEndpointCount { projectId: string; projectName: string; total: number; rest: number; async: number; withRules: number; mapped: number }

export interface EndpointReportRow {
  projectId: string; projectName: string; id: string; name: string; kind: 'REST' | 'ASYNC'; method: string | null; path: string | null
  operation: string | null; channel: string | null; protocol: string | null; summary: string | null; tags: string[]
  implementationStyle: string; requestPayload: string | null; responses: string[]; messagePayload: string | null
  parameters: number; rules: number; security: string[]; capabilities: string[]; application: string | null; repository: string | null
}

export interface EndpointsReport { total: number; perProject: ProjectEndpointCount[]; endpoints: EndpointReportRow[] }

export interface ObjectReportRow {
  projectId: string; projectName: string; id: string; name: string; role: 'OBJECT' | 'STRUCTURE'; description: string | null
  fields: number; requiredFields: number; objectFields: number; linkedObjects: string[]; usedBy: number; usages: string[]
}

export interface ObjectsReport { total: number; objects: number; structures: number; payloads: ObjectReportRow[] }

export interface LinkedObjectCount {
  projectId: string; projectName: string; objectId: string; objectName: string; objectRole: 'OBJECT' | 'STRUCTURE'; fields: number; heldBy: string[]
}

export interface FieldReportRow {
  projectId: string; projectName: string; payloadId: string; payloadName: string; payloadRole: 'OBJECT' | 'STRUCTURE'; position: number
  name: string; type: string; itemType: string | null; required: boolean; linkedObjectId: string | null; linkedObject: string | null
  linkedObjectRole: 'OBJECT' | 'STRUCTURE' | null; constraints: string; description: string | null; inFieldInventory: boolean
}

export interface FieldsReport { total: number; linked: number; linkedObjects: number; perObject: LinkedObjectCount[]; fields: FieldReportRow[] }

export interface ReportData { projects: ProjectsReport; endpoints: EndpointsReport; objects: ObjectsReport; fields: FieldsReport }

// ---- The capability map ----

export interface MapCapability { id: string; parentId: string | null; level: number; name: string; code: string | null; description: string | null; endpointIds: string[] }
export interface MapUse { payloadId: string; how: string }
export interface MapRule { id: string; position: number; name: string; type: string; typeLabel: string; condition: string | null; payloadIds: string[]; errorCodes: number }
export interface MapEndpoint {
  id: string; name: string; kind: 'REST' | 'ASYNC'; method: string | null; path: string | null; operation: string | null; channel: string | null
  protocol: string | null; summary: string | null; uses: MapUse[]; rules: MapRule[]
}
export interface MapField { name: string; type: string; itemType: string | null; required: boolean; refPayloadId: string | null; constraints: string; description: string | null }
export interface MapPayload { id: string; name: string; role: 'OBJECT' | 'STRUCTURE'; description: string | null; fields: MapField[] }
export interface CapabilityMap {
  projectId: string; projectName: string; levelNames: string[]; capabilities: MapCapability[]; endpoints: MapEndpoint[]; payloads: MapPayload[]
}

// ---- The shared library ----

export interface LibrarySelection { objectIds?: string[]; fieldIds?: string[]; errorCodeIds?: string[] }
export interface CopyResult { created: string[]; reused: string[]; renamed: string[] }
export interface LibraryUsage { libraryId: string; projects: { id: string; name: string }[] }
export interface LibraryView { projectId: string; name: string; objects: number; fields: number; errorCodes: number; usage: LibraryUsage[]; note: string | null }

// ---------------------------------------------------------------- reference data (capability classification)

export type ReferenceKind = 'CHANNEL' | 'SEGMENT' | 'ENTITY' | 'APPLICATION' | 'REPOSITORY'

export interface ReferenceValue {
  id: string
  kind: ReferenceKind
  code: string
  label: string | null
  position: number
  /** Retired values stay on the capabilities that have them, but can't be picked any more. */
  active: boolean
  /** How many capabilities (or endpoints) have it. */
  usedBy: number
  /** A repository's application (its code), if it belongs to one. */
  application?: string | null
  /** An application's or repository's short code in front of its APIs' error codes: PAY, SGQR. */
  errorPrefix?: string | null
}

export interface ReferenceData {
  channels: ReferenceValue[]
  segments: ReferenceValue[]
  entities: ReferenceValue[]
  /** For endpoints: the application each belongs to, and the repository its code lives in. */
  applications: ReferenceValue[]
  repositories: ReferenceValue[]
}

export interface ReferenceValueRequest {
  code: string
  label?: string | null
  active?: boolean
  position?: number | null
  /** For a repository: its application's code; empty for none; left out, it stays. */
  application?: string | null
  /** For an application or repository: its error code prefix; empty for none; left out, it stays. */
  errorPrefix?: string | null
}

// ---------------------------------------------------------------- sign-in and access

export type Feature =
  | 'PROJECT_VIEW' | 'REPORTS_VIEW' | 'CODE_DOWNLOAD'
  | 'PROJECT_CREATE' | 'PROJECT_SETTINGS' | 'PROJECT_DELETE' | 'CAPABILITY_EDIT' | 'ENDPOINT_EDIT' | 'RULE_EDIT'
  | 'OBJECT_EDIT' | 'FIELD_INVENTORY_EDIT' | 'ERROR_CODE_EDIT' | 'LIBRARY_EDIT' | 'DATABASE_EDIT'
  | 'CHANGE_SUBMIT' | 'CHANGE_APPROVE' | 'DIRECT_EDIT'
  | 'USER_ADMIN' | 'ROLE_ADMIN' | 'REFERENCE_DATA_ADMIN' | 'APPLICATION_ADMIN' | 'AUDIT_VIEW' | 'LOG_VIEW'
  | 'INTEL_VIEW' | 'REPOSITORY_MANAGE' | 'STANDARDS_REVIEW' | 'CANONICAL_EDIT' | 'CANONICAL_APPROVE'
  // Editions add their own:
  | 'BITBUCKET_PUSH' | 'AGENT_RUN'

export type UserSource = 'BUILTIN' | 'BITBUCKET'

export interface SignedInUser {
  id: string
  username: string
  displayName: string | null
  email: string | null
  source: UserSource
  roles: string[]
  features: Feature[]
  mustChangePassword: boolean
}

export interface SignInMethod {
  source: UserSource
  label: string
}

export interface Me {
  /** Off: one person on their own computer, everything allowed. */
  authEnabled: boolean
  /** Four-eyes approval is on. */
  approval: boolean
  signedIn: boolean
  user: SignedInUser | null
  methods: SignInMethod[]
}

export interface FeatureInfo {
  feature: Feature
  group: string
  label: string
  description: string
}

export interface Role {
  id: string
  name: string
  description: string | null
  /** Viewer, SA Maker, SA Checker and Admin: can't be deleted or renamed. */
  systemRole: boolean
  features: Feature[]
  users: number
}

export interface RoleRequest {
  name: string
  description?: string | null
  features?: Feature[]
}

export interface AppUser {
  id: string
  username: string
  displayName: string | null
  email: string | null
  source: UserSource
  active: boolean
  locked: boolean
  mustChangePassword: boolean
  createdAt: string
  lastLoginAt: string | null
  roleIds: string[]
  roles: string[]
  /** A SpecForge account with a password set; false until an admin sets one (e.g. people who used to sign in with LDAP). */
  hasPassword?: boolean
}

export interface AppUserRequest {
  username?: string
  displayName?: string | null
  email?: string | null
  source?: UserSource
  active?: boolean
  /** Built-in accounts: a new password (the user must change it at next sign-in). */
  password?: string
  roleIds?: string[]
}

export interface AuditEvent {
  id: string
  at: string
  username: string | null
  action: string
  target: string | null
  details: string | null
}

// ---------------------------------------------------------------- four-eyes approval

export type ChangeKind = 'CREATE' | 'UPDATE' | 'DELETE'
export type ApprovalStatus = 'DRAFT' | 'SUBMITTED' | 'REJECTED' | 'APPROVED' | 'CANCELLED'

export interface OpenChange {
  id: string
  kind: ChangeKind
  status: ApprovalStatus
  maker: string
  title: string | null
  draftId: string | null
  projectId: string | null
  libraryDraft: boolean
}

export interface DiffItem {
  section: string
  key: string
  change: 'ADDED' | 'REMOVED' | 'CHANGED'
  before: unknown
  after: unknown
  /** The item's live version, and the version approving the change gives it. */
  fromVersion?: number | null
  toVersion?: number | null
}

export interface Change {
  id: string
  kind: ChangeKind
  status: ApprovalStatus
  projectId: string | null
  draftId: string | null
  projectName: string
  library: boolean
  title: string | null
  description: string | null
  maker: string
  createdAt: string
  submittedAt: string | null
  checker: string | null
  decidedAt: string | null
  decisionComment: string | null
  /** Made by the signed-in user. */
  mine: boolean
  /** The signed-in user can change the working copy now. */
  canEdit: boolean
  /** The signed-in user can approve or reject it now. */
  canApprove: boolean
  /** The live project changed after this change started: approving it would undo that. */
  stale: boolean
  summary: { added: number; removed: number; changed: number } | null
  items: DiffItem[] | null
}

// ---------------------------------------------------------------- item versions

export type ItemKind = 'CAPABILITY' | 'ENDPOINT' | 'OBJECT' | 'FIELD' | 'ERROR_CODE' | 'TABLE' | 'VIEW'

export interface ItemVersionInfo {
  kind: ItemKind
  /** The item's name; a capability's path from L1 ("Payments › Cards"); an error code's code. */
  key: string
  version: number
  removed: boolean
  changedAt: string
  changedBy: string | null
  changeId: string | null
  note: string | null
}

export interface ProjectVersions {
  liveProjectId: string | null
  /** The versions shown are those of the live project this working copy is of. */
  workingCopy: boolean
  items: ItemVersionInfo[]
}

export interface VersionHistoryEntry {
  version: number
  removed: boolean
  changedAt: string
  changedBy: string | null
  changeId: string | null
  note: string | null
  content: unknown
}

// ---------------------------------------------------------------- flows

/** FULL: every step of each API; CALLS: only the calls and messages between parties. */
export type FlowDetail = 'FULL' | 'CALLS'

export interface FlowStep {
  endpointId: string
  endpointName: string | null
  kind: EndpointKind | null
  /** "POST /payments" or "RECEIVE fast.settlement.results". */
  route: string | null
  /** Who calls it (for a message it sends: who receives it); empty for the default. */
  actor: string | null
  note: string | null
}

export interface Flow {
  id: string
  projectId: string
  name: string
  description: string | null
  position: number
  detail: FlowDetail
  steps: FlowStep[]
  /** Its diagram, among the project's diagrams. */
  diagramId: string
}

export interface FlowRequest {
  name: string
  description?: string | null
  detail?: FlowDetail
  steps: { endpointId: string; actor?: string | null; note?: string | null }[]
}

// ---------------------------------------------------------------- database design

export type DbDialect = 'POSTGRESQL' | 'ORACLE' | 'MYSQL' | 'MARIADB'
export type ColumnType = 'VARCHAR' | 'CHAR' | 'TEXT' | 'SMALLINT' | 'INTEGER' | 'BIGINT' | 'DECIMAL' | 'BOOLEAN' | 'DATE' | 'TIME'
  | 'TIMESTAMP' | 'UUID' | 'BLOB' | 'JSON'
export type OnDelete = 'NO_ACTION' | 'CASCADE' | 'SET_NULL' | 'RESTRICT'

export interface ColumnDef {
  name: string
  type: ColumnType
  /** Characters (VARCHAR, CHAR) or precision (DECIMAL). */
  length?: number | null
  scale?: number | null
  nullable?: boolean | null
  primaryKey?: boolean | null
  unique?: boolean | null
  defaultValue?: string | null
  description?: string | null
  /** The field of the table's object this column stores. */
  field?: string | null
  /** A link: the table (and column) this column points to. */
  references?: string | null
  referencesColumn?: string | null
  onDelete?: OnDelete | null
}

export interface IndexDef {
  name?: string | null
  columns: string[]
  unique?: boolean | null
}

export interface TableDef {
  name: string
  description?: string | null
  /** The object (payload) whose records the table stores. */
  object?: string | null
  columns: ColumnDef[]
  indexes: IndexDef[]
}

export interface DbTable extends TableDef {
  id: string
  position: number
  /** "table.column" of each column that links here. */
  referencedBy: string[]
}

export interface JoinDef {
  type: 'INNER' | 'LEFT'
  table: string
  /** "table.column" of a table already in the view. */
  leftColumn: string
  /** A column of the joined table. */
  rightColumn: string
}

export interface ViewColumnDef {
  expression: string
  alias?: string | null
}

export interface ViewDef {
  name: string
  description?: string | null
  from?: string | null
  joins: JoinDef[]
  columns: ViewColumnDef[]
  where?: string | null
  /** A SELECT written by hand, used instead of the builder. */
  sql?: string | null
}

export interface DbView extends ViewDef {
  id: string
  position: number
  /** The SELECT the view runs. */
  select: string
}

export interface DbProblem {
  severity: 'ERROR' | 'WARNING'
  where: string
  message: string
}

export interface DatabaseDesign {
  dialect: DbDialect
  dialects: { dialect: DbDialect; label: string }[]
  tables: DbTable[]
  views: DbView[]
  problems: DbProblem[]
}

// ---- endpoint dependencies and code libraries

/** An object an endpoint needs; {@code usedAs} says why, e.g. "request body", "inside Order (items)". */
export interface ObjectDependency {
  id: string
  name: string
  role: string | null
  fromLibrary: boolean
  fieldCount: number
  usedAs: string[]
}

export interface ErrorCodeDependency {
  id: string
  code: string
  status: number
  message: string
  usedAs: string[]
}

/** A call an enrich step makes; endpointId/endpointName: the API it is linked to, if any. */
export interface ServiceDependency {
  step: string
  serviceName: string
  httpMethod: string
  url: string | null
  endpointId: string | null
  endpointName: string | null
  requestObject: string | null
  responseObject: string | null
  targetField: string | null
  clientClass: string | null
}

/** fix: where it is fixed: "io", "rules", "error-responses" (automatic), or null. */
export interface DependencyIssue {
  severity: 'ERROR' | 'WARNING' | 'INFO'
  message: string
  fix: 'io' | 'rules' | 'error-responses' | null
}

export interface RequiredLibrary {
  coordinates: string
  reason: string
}

export interface EndpointDependencies {
  endpointId: string
  endpointName: string
  objects: ObjectDependency[]
  errorCodes: ErrorCodeDependency[]
  services: ServiceDependency[]
  libraries: RequiredLibrary[]
  missingErrorStatuses: string[]
  codeReady: boolean
  issues: DependencyIssue[]
}

export interface MavenDependency {
  groupId: string
  artifactId: string
  version: string | null
  scope: string | null
}

export interface CodeLibrary {
  key: string
  label: string
  description: string
  dependencies: MavenDependency[]
}

/** chosen: catalogue keys or Maven coordinates the project adds; required: everything the generated pom has, and why. */
export interface CodeLibrariesView {
  chosen: string[]
  catalog: CodeLibrary[]
  required: RequiredLibrary[]
}

// ---- the server's log (Administration -> Logs)

/** One log entry; message includes the stack trace, if any. user and requestId are null when there were none. */
export interface LogEntry {
  time: string
  level: 'TRACE' | 'DEBUG' | 'INFO' | 'WARN' | 'ERROR'
  user: string | null
  requestId: string | null
  logger: string
  message: string
}

/** available: there is a log file; level: SpecForge's level now; entries newest first; more: older ones match too. */
export interface LogsView {
  available: boolean
  file: string | null
  level: string
  entries: LogEntry[]
  more: boolean
}
