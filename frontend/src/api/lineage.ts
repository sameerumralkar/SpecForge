import { request } from './client'

// ---- lineage, impact analysis and the dashboard (all read-only, under /api/intel)

export type NodeType = 'REPOSITORY' | 'SOURCE_FILE' | 'DISCOVERED_OBJECT' | 'DISCOVERED_FIELD' | 'CANONICAL_FIELD' | 'CANONICAL_OBJECT'
  | 'PROJECT_FIELD' | 'SPEC_OBJECT' | 'ENDPOINT'
export type StartType = Exclude<NodeType, 'REPOSITORY' | 'SOURCE_FILE'>
export type Basis = 'SCANNED' | 'APPROVED' | 'PROPOSED' | 'DRAFT' | 'RECORDED'
export type Level = 'ADDITIVE' | 'COMPATIBLE' | 'UNKNOWN' | 'POTENTIALLY_BREAKING' | 'BREAKING'
export type Direction = 'REQUEST' | 'RESPONSE' | 'UNKNOWN'

export const NODE_TYPES: NodeType[] = ['REPOSITORY', 'SOURCE_FILE', 'DISCOVERED_OBJECT', 'DISCOVERED_FIELD', 'CANONICAL_FIELD', 'CANONICAL_OBJECT',
  'PROJECT_FIELD', 'SPEC_OBJECT', 'ENDPOINT']

export const NODE_LABEL: Record<NodeType, string> = {
  REPOSITORY: 'Repository', SOURCE_FILE: 'Source file', DISCOVERED_OBJECT: 'Discovered object', DISCOVERED_FIELD: 'Discovered field',
  CANONICAL_FIELD: 'Canonical field', CANONICAL_OBJECT: 'Canonical object', PROJECT_FIELD: 'Project field inventory',
  SPEC_OBJECT: 'API specification', ENDPOINT: 'Endpoint',
}

export const BASIS_LABEL: Record<Basis, string> = {
  SCANNED: 'Read from the source', APPROVED: 'Approved', PROPOSED: 'Proposed (inferred, not reviewed)', DRAFT: 'In an unapproved version',
  RECORDED: 'Stored in the project',
}

export const LEVEL_LABEL: Record<Level, string> = {
  ADDITIVE: 'Additive', COMPATIBLE: 'Compatible', UNKNOWN: 'Unknown', POTENTIALLY_BREAKING: 'Potentially breaking', BREAKING: 'Breaking',
}

export interface LineageNode {
  key: string
  type: NodeType
  id: string
  name: string
  detail: string | null
  status: string | null
  projectId: string | null
  repositoryId: string | null
  removed: boolean
  facts: string[]
}

export interface LineageEdge {
  from: string
  to: string
  relation: string
  basis: Basis
  detail: string | null
}

export interface Lineage {
  start: string
  nodes: LineageNode[]
  edges: LineageEdge[]
  truncated: boolean
  counts: Partial<Record<NodeType, number>>
  notes: string[]
}

export interface ContractChange {
  property: string
  aspect: string
  before: string | null
  after: string | null
  request: Level
  response: Level
  reason: string
}

export interface ImpactItem {
  kind: string
  id: string | null
  name: string
  detail: string | null
  projectId: string | null
  repositoryId: string | null
  level: Level | null
  why: string | null
}

export interface EndpointImpact {
  endpointId: string
  name: string
  route: string
  projectId: string
  projectName: string
  workingCopy: boolean
  direction: Direction
  place: string
  via: string | null
  level: Level
  reasons: string[]
}

export interface SpecImpact {
  projectId: string
  projectName: string
  workingCopy: boolean
  level: Level | null
  endpoints: number
  objects: string[]
}

export interface Comparison {
  title: string
  asRequest: Level
  asResponse: Level
  changes: ContractChange[]
}

export interface ImpactReport {
  subject: { kind: string; id: string; name: string; description: string }
  overall: Level
  asRequest: Level
  asResponse: Level
  changes: ContractChange[]
  comparisons: Comparison[]
  repositories: ImpactItem[]
  objects: ImpactItem[]
  fields: ImpactItem[]
  specifications: SpecImpact[]
  endpoints: EndpointImpact[]
  notes: string[]
}

export interface ScanChange {
  id: string
  subjectType: 'OBJECT' | 'FIELD' | 'RELATIONSHIP'
  changeType: 'ADDED' | 'CHANGED' | 'REMOVED'
  summary: string | null
  subjectId: string
  objectId: string | null
  level: Level
  canonicalMappings: number
}

export interface Count {
  key: string
  count: number
}

export interface Dashboard {
  at: string
  repositories: {
    repositories: number; scans: number; succeeded: number; partial: number; failed: number; running: number; objects: number; fields: number
    relationships: number; technologies: Count[]; files: Count[]
    recent: { id: string; repositoryId: string; repositoryName: string; status: string; requestedAt: string; finishedAt: string | null
      objectsFound: number; fieldsFound: number; changes: number }[]
  }
  standardization: {
    domains: number; canonicalFields: number; approvedFields: number; canonicalObjects: number; approvedObjects: number
    fieldDuplicates: number; objectDuplicates: number; openFieldCandidates: number; openObjectCandidates: number; submittedVersions: number
    proposedMappings: number; pendingReviews: number; mappedFieldsApproved: number; mappedFieldsProposed: number; mappedObjectsApproved: number
    mappedObjectsProposed: number
    coverage: { id: string; name: string; lastScanStatus: string; lastScanDate: string | null; objects: number; fields: number
      fieldsApproved: number; fieldsProposed: number }[]
  }
  reuse: {
    reusedObjects: number; specifications: number; totalSpecifications: number; unusedCount: number
    mostReused: { id: string; name: string; projects: number; copies: number }[]
    unused: { id: string; name: string }[]
  }
}

/** A link to the lineage page that starts from this item. */
export function lineageLink(type: StartType, id: string) {
  const page = type === 'DISCOVERED_FIELD' || type === 'CANONICAL_FIELD' || type === 'PROJECT_FIELD' ? 'fields' : 'objects'
  return `/intel/lineage/${page}?type=${type}&id=${id}`
}

const base = '/api/intel'

export const lineageApi = {
  lineage: (type: StartType, id: string) => request<Lineage>('GET', `${base}/lineage/${type}/${id}`),
  canonicalVersion: (versionId: string) => request<ImpactReport>('GET', `${base}/impact/canonical-versions/${versionId}`),
  scanChanges: (scanId: string) => request<ScanChange[]>('GET', `${base}/impact/scans/${scanId}`),
  discoveredChange: (changeId: string) => request<ImpactReport>('GET', `${base}/impact/discovered-changes/${changeId}`),
  specChange: (changeId: string) => request<ImpactReport>('GET', `${base}/impact/spec-changes/${changeId}`),
  dashboard: () => request<Dashboard>('GET', `${base}/dashboard`),
}

export const lineageKeys = {
  lineage: (type: string, id: string) => ['intel', 'lineage', type, id] as const,
  impact: (kind: string, id: string) => ['intel', 'impact', kind, id] as const,
  scanChanges: (scanId: string) => ['intel', 'impact', 'scan', scanId] as const,
  dashboard: ['intel', 'dashboard'] as const,
}
