import { request, send } from './client'

// ---- repository intelligence: repositories, scans, discovered inventories

/** LOCAL: a folder on the server; GIT: a URL; UPLOAD: files sent from someone's computer. */
export type RepositoryType = 'LOCAL' | 'GIT' | 'UPLOAD'
export type ScanStatus = 'NEVER' | 'QUEUED' | 'RUNNING' | 'SUCCEEDED' | 'PARTIAL' | 'FAILED' | 'CANCELLED'
export type ScanType = 'FULL' | 'INCREMENTAL'

export interface TechnologyCount {
  label: string
  files: number
  extracted: boolean
}

export interface Capability {
  technology: string
  label: string
  extracted: boolean
  scanner: string | null
  extracts: string[]
}

export interface RepositoryRequest {
  name: string
  location: string
  type: RepositoryType
  branch?: string | null
  credentialRef?: string | null
  businessDomain?: string | null
  description?: string | null
  includePaths?: string | null
  excludePaths?: string | null
}

export interface Repository extends RepositoryRequest {
  id: string
  credentialConfigured: boolean
  detectedTechnologies: Record<string, TechnologyCount>
  lastCommitId: string | null
  lastScanId: string | null
  lastScanDate: string | null
  scanStatus: ScanStatus
  objects: number
  fields: number
  createdBy: string | null
  createdAt: string
  activeScan: Scan | null
  /** An uploaded repository's files are on the server. */
  uploaded: boolean
}

/** What an upload kept, and what it left out. */
export interface UploadResult {
  files: number
  bytes: number
  skipped: number
  skippedExamples: string[]
}

export interface UnsupportedReport {
  technologies?: { technology: string; label: string; files: number; reason: string }[]
  constructs?: { construct: string; count: number; example: string }[]
}

export interface Scan {
  id: string
  repositoryId: string
  repositoryName: string | null
  type: ScanType
  status: ScanStatus
  branch: string | null
  commitId: string | null
  previousCommitId: string | null
  requestedBy: string | null
  requestedAt: string
  startedAt: string | null
  finishedAt: string | null
  filesTotal: number
  filesScanned: number
  filesUnchanged: number
  filesUnsupported: number
  filesFailed: number
  objectsFound: number
  fieldsFound: number
  objectsAdded: number
  objectsChanged: number
  objectsRemoved: number
  fieldsAdded: number
  fieldsChanged: number
  fieldsRemoved: number
  technologies: Record<string, TechnologyCount>
  unsupported: UnsupportedReport
  errors: { path: string; message: string }[]
  progressMessage: string | null
  cancelRequested: boolean
}

export interface Page<T> {
  items: T[]
  total: number
  page: number
  size: number
}

export interface ObjectRow {
  id: string
  name: string
  qualifiedName: string
  objectType: string
  technology: string
  repositoryId: string
  repositoryName: string | null
  path: string | null
  namespace: string | null
  businessDomain: string | null
  domainSource: 'CONFIGURED' | 'DECLARED' | 'INFERRED' | null
  fields: number
  removed: boolean
}

export interface FieldRow {
  id: string
  name: string
  serializedName: string | null
  dataType: string
  normalizedType: string
  itemType: string | null
  refTypeName: string | null
  lengthMax: number | null
  precision: number | null
  scale: number | null
  required: boolean
  nullable: boolean | null
  description: string | null
  objectId: string
  objectName: string | null
  repositoryId: string
  repositoryName: string | null
  path: string | null
  removed: boolean
}

export interface FieldView {
  id: string
  name: string
  serializedName: string | null
  position: number
  dataType: string
  normalizedType: string
  itemType: string | null
  refTypeName: string | null
  lengthMin: number | null
  lengthMax: number | null
  precision: number | null
  scale: number | null
  required: boolean
  nullable: boolean | null
  defaultValue: string | null
  constraints: Record<string, unknown>
  enumValues: string[]
  description: string | null
  annotations: string[]
  line: number | null
  removed: boolean
}

export interface RelationshipView {
  id: string
  type: string
  cardinality: string | null
  viaField: string | null
  fromObjectId: string
  fromName: string | null
  toObjectId: string | null
  toName: string
  resolved: boolean
}

export interface ChangeView {
  id: string
  scanId: string
  subjectType: 'OBJECT' | 'FIELD' | 'RELATIONSHIP'
  changeType: 'ADDED' | 'CHANGED' | 'REMOVED'
  summary: string
  before: string | null
  after: string | null
  commitId: string | null
  at: string
}

export interface Lineage {
  repositoryId: string
  repositoryName: string | null
  repositoryLocation: string | null
  branch: string | null
  commitId: string | null
  artifactId: string
  path: string | null
  line: number | null
  objectId: string
  objectName: string
  fieldId: string | null
  fieldName: string | null
}

export interface ArtifactView {
  id: string
  path: string
  technologies: string | null
  extractor: string | null
  status: 'EXTRACTED' | 'UNSUPPORTED' | 'DETECTED' | 'FAILED'
  message: string | null
  commitId: string | null
  sizeBytes: number | null
  removed: boolean
}

export interface ObjectDetail {
  object: ObjectRow
  description: string | null
  parentName: string | null
  enclosingName: string | null
  lineStart: number | null
  lineEnd: number | null
  sourceCommit: string | null
  annotations: string[]
  facts: Record<string, unknown>
  inferred: Record<string, unknown>
  definition: string | null
  artifact: ArtifactView | null
  fields: FieldView[]
  outgoing: RelationshipView[]
  incoming: RelationshipView[]
  history: ChangeView[]
  lineage: Lineage
}

export interface FieldDetail {
  field: FieldView
  object: ObjectRow
  history: ChangeView[]
  lineage: Lineage
}

export interface SourceView {
  path: string
  content: string | null
  lineStart: number | null
  lineEnd: number | null
  available: boolean
  changed: boolean
  note: string | null
}

export interface ObjectFilter {
  q?: string
  repositoryId?: string
  technology?: string
  objectType?: string
  domain?: string
  includeRemoved?: boolean
  page?: number
  size?: number
  sort?: string
  desc?: boolean
}

export interface FieldFilter {
  q?: string
  repositoryId?: string
  objectId?: string
  type?: string
  required?: boolean
  includeRemoved?: boolean
  page?: number
  size?: number
  sort?: string
  desc?: boolean
}

function query(filter: object): string {
  const q = new URLSearchParams()
  Object.entries(filter).forEach(([k, v]) => { if (v !== undefined && v !== null && v !== '') q.set(k, String(v)) })
  return q.size ? `?${q}` : ''
}

const base = '/api/intel'

export const intel = {
  capabilities: () => request<Capability[]>('GET', `${base}/capabilities`),
  credentials: () => request<{ name: string; configured: boolean }[]>('GET', `${base}/credentials`),
  repositories: () => request<Repository[]>('GET', `${base}/repositories`),
  repository: (id: string) => request<Repository>('GET', `${base}/repositories/${id}`),
  createRepository: (body: RepositoryRequest) => request<Repository>('POST', `${base}/repositories`, body),
  updateRepository: (id: string, body: RepositoryRequest) => request<Repository>('PUT', `${base}/repositories/${id}`, body),
  deleteRepository: (id: string) => request<void>('DELETE', `${base}/repositories/${id}`),
  /** A zip of the repository's files, replacing the previous upload. */
  upload: (id: string, zip: Blob) => send<UploadResult>(`${base}/repositories/${id}/upload`, zip, 'application/zip'),
  files: (id: string) => request<ArtifactView[]>('GET', `${base}/repositories/${id}/files`),
  /** {@code username}: the user name the token is sent with; left out, the signed-in user's (x-token-auth with sign-in off). */
  scan: (id: string, type: ScanType, token?: string, username?: string) =>
    request<Scan>('POST', `${base}/repositories/${id}/scans`, { type, token: token || null, username: (token && username?.trim()) || null }),
  scans: (repositoryId?: string) =>
    request<Scan[]>('GET', repositoryId ? `${base}/repositories/${repositoryId}/scans` : `${base}/scans`),
  scanDetail: (id: string) => request<Scan>('GET', `${base}/scans/${id}`),
  scanChanges: (id: string) => request<ChangeView[]>('GET', `${base}/scans/${id}/changes`),
  cancelScan: (id: string) => request<Scan>('POST', `${base}/scans/${id}/cancel`),
  objects: (filter: ObjectFilter) => request<Page<ObjectRow>>('GET', `${base}/objects${query(filter)}`),
  object: (id: string) => request<ObjectDetail>('GET', `${base}/objects/${id}`),
  source: (id: string) => request<SourceView>('GET', `${base}/objects/${id}/source`),
  fields: (filter: FieldFilter) => request<Page<FieldRow>>('GET', `${base}/fields${query(filter)}`),
  field: (id: string) => request<FieldDetail>('GET', `${base}/fields/${id}`),
}

export const intelKeys = {
  all: ['intel'] as const,
  repositories: ['intel', 'repositories'] as const,
  repository: (id: string) => ['intel', 'repositories', id] as const,
  files: (id: string) => ['intel', 'repositories', id, 'files'] as const,
  scans: (repositoryId?: string) => ['intel', 'scans', repositoryId ?? 'all'] as const,
  scan: (id: string) => ['intel', 'scan', id] as const,
  objects: (f: ObjectFilter) => ['intel', 'objects', f] as const,
  object: (id: string) => ['intel', 'object', id] as const,
  fields: (f: FieldFilter) => ['intel', 'fields', f] as const,
  field: (id: string) => ['intel', 'field', id] as const,
  capabilities: ['intel', 'capabilities'] as const,
}

export const ACTIVE: ScanStatus[] = ['QUEUED', 'RUNNING']
