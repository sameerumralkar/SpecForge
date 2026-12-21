import { request } from './client'
import type { FieldDefinition, FieldType } from './types'

// ---- the canonical registry: domains, canonical fields and objects, versions, mappings, and their use in projects

export type Kind = 'FIELD' | 'OBJECT'
export type VersionStatus = 'DRAFT' | 'SUBMITTED' | 'REJECTED' | 'APPROVED' | 'SUPERSEDED'
export type MappingStatus = 'PROPOSED' | 'APPROVED' | 'REJECTED'
export type MappingType = 'EQUIVALENT' | 'TRANSFORMED' | 'PARTIAL'
export type RelationshipType = 'COMPOSES' | 'REFERENCES' | 'INHERITS'
export type Cardinality = '1' | '0..1' | '0..*' | '1..*'

export interface Domain {
  id: string
  name: string
  description: string | null
  owner: string | null
  fields: number
  objects: number
  createdBy: string | null
  createdAt: string
  updatedBy: string | null
  updatedAt: string
}

export interface DomainRequest {
  name: string
  description?: string | null
  owner?: string | null
}

export interface FieldDef {
  type: FieldType | null
  itemType?: FieldType | null
  format?: string | null
  description?: string | null
  example?: string | null
  minLength?: number | null
  maxLength?: number | null
  minimum?: number | null
  maximum?: number | null
  pattern?: string | null
  enumValues?: string[]
  aliases?: string[]
}

export interface ObjectDef {
  description: string | null
  example: string | null
}

export interface Summary {
  id: string
  kind: Kind
  name: string
  domainId: string | null
  domainName: string | null
  status: 'DRAFT' | 'ACTIVE'
  currentVersion: number | null
  openVersion: number | null
  openStatus: VersionStatus | null
  type: string | null
  description: string | null
  fields: number
  mappings: number
  uses: number
  updatedBy: string | null
  updatedAt: string
}

export interface MemberView {
  canonicalFieldId: string
  fieldName: string
  propertyName: string
  required: boolean
  description: string | null
  fieldVersion: number | null
  fieldCurrentVersion: number | null
  fieldStatus: string
  definition: FieldDef | null
  newerAvailable: boolean
}

export interface RelationshipView {
  targetObjectId: string
  targetName: string
  targetVersion: number | null
  targetCurrentVersion: number | null
  type: RelationshipType
  propertyName: string | null
  cardinality: Cardinality
  required: boolean
  description: string | null
  newerAvailable: boolean
}

export interface VersionView {
  id: string
  kind: Kind
  subjectId: string
  name: string
  version: number
  status: VersionStatus
  definition: FieldDef | ObjectDef
  members: MemberView[]
  relationships: RelationshipView[]
  changeNote: string | null
  createdBy: string | null
  createdAt: string
  updatedAt: string
  submittedBy: string | null
  submittedAt: string | null
  decidedBy: string | null
  decidedAt: string | null
  decisionComment: string | null
  canEdit: boolean
  canApprove: boolean
  /** Why it can't be approved now (fields not approved yet, or you submitted it). */
  approveBlockedBy: string | null
}

export interface VersionSummary {
  id: string
  kind: Kind
  subjectId: string
  name: string
  domainName: string | null
  version: number
  status: VersionStatus
  changeNote: string | null
  createdBy: string | null
  createdAt: string
  submittedBy: string | null
  submittedAt: string | null
  decidedBy: string | null
  decidedAt: string | null
  proposedMappings: number
}

export interface DiscoveredRef {
  id: string
  name: string
  objectName: string | null
  objectId: string
  repositoryName: string | null
  repositoryId: string
  path: string | null
  type: string
  removed: boolean
}

export interface MappingView {
  id: string
  kind: Kind
  canonicalId: string
  canonicalName: string
  discovered: DiscoveredRef | null
  mappingType: MappingType
  transformation: string | null
  status: MappingStatus
  createdBy: string | null
  createdAt: string
  decidedBy: string | null
  decidedAt: string | null
  decisionComment: string | null
}

export interface Detail {
  summary: Summary
  current: VersionView | null
  open: VersionView | null
  versions: VersionSummary[]
  mappings: MappingView[]
  /** The mappings exist but the reader may not see repository content. */
  mappingsHidden: boolean
  usedIn: { objectId: string; objectName: string; version: number; status: string }[]
  projects: { projectId: string; projectName: string; payloadName: string; version: number }[]
}

export interface FieldRequest {
  name: string
  domainId?: string | null
  definition: FieldDef
  changeNote?: string | null
}

export interface MemberRequest {
  canonicalFieldId: string
  propertyName?: string | null
  required: boolean
  description?: string | null
}

export interface RelationshipRequest {
  targetObjectId: string
  type: RelationshipType
  propertyName?: string | null
  cardinality: Cardinality
  required: boolean
  description?: string | null
}

export interface ObjectRequest {
  name: string
  domainId?: string | null
  description?: string | null
  example?: string | null
  changeNote?: string | null
  members: MemberRequest[]
  relationships: RelationshipRequest[]
}

export interface ImportResult {
  detail: Detail
  notes: string[]
}

export interface Queue {
  versions: VersionSummary[]
  mappings: MappingView[]
}

export interface ReferenceView {
  id: string
  payloadId: string
  payloadName: string | null
  canonicalObjectId: string
  canonicalName: string | null
  version: number
  latestVersion: number | null
  updateAvailable: boolean
  /** The project changed its copy since it was made. */
  modified: boolean
  createdBy: string | null
  createdAt: string
  updatedAt: string
}

export interface UseResult {
  created: string[]
  updated: string[]
  kept: string[]
  references: ReferenceView[]
}

const base = '/api/canonical'
const kindPath = (k: Kind) => (k === 'FIELD' ? 'fields' : 'objects')

function query(filter: object): string {
  const q = new URLSearchParams()
  Object.entries(filter).forEach(([k, v]) => { if (v !== undefined && v !== null && v !== '') q.set(k, String(v)) })
  return q.size ? `?${q}` : ''
}

/** What using canonical fields did: field inventory entries created, and those already there. */
export interface UseFieldsResult {
  created: string[]
  kept: string[]
}

export interface ListFilter {
  q?: string
  domainId?: string
  status?: string
}

export const registry = {
  domains: () => request<Domain[]>('GET', `${base}/domains`),
  createDomain: (body: DomainRequest) => request<Domain>('POST', `${base}/domains`, body),
  updateDomain: (id: string, body: DomainRequest) => request<Domain>('PUT', `${base}/domains/${id}`, body),
  deleteDomain: (id: string) => request<void>('DELETE', `${base}/domains/${id}`),

  list: (kind: Kind, f: ListFilter) => request<Summary[]>('GET', `${base}/${kindPath(kind)}${query(f)}`),
  detail: (kind: Kind, id: string) => request<Detail>('GET', `${base}/${kindPath(kind)}/${id}`),
  createField: (body: FieldRequest) => request<Detail>('POST', `${base}/fields`, body),
  updateField: (id: string, body: FieldRequest) => request<Detail>('PUT', `${base}/fields/${id}/draft`, body),
  createObject: (body: ObjectRequest) => request<Detail>('POST', `${base}/objects`, body),
  updateObject: (id: string, body: ObjectRequest) => request<Detail>('PUT', `${base}/objects/${id}/draft`, body),
  fieldFromDiscovered: (discoveredFieldIds: string[], name?: string, domainId?: string | null) =>
    request<ImportResult>('POST', `${base}/fields/from-discovered`, { discoveredFieldIds, name: name || null, domainId: domainId || null }),
  objectFromWorkbench: (discoveredObjectId: string, name?: string, domainId?: string | null) =>
    request<ImportResult>('POST', `${base}/objects/from-workbench`, { discoveredObjectId, name: name || null, domainId: domainId || null }),
  openApi: (id: string, version?: number | null) =>
    request<{ yaml: string; schemas: string[] }>('GET', `${base}/objects/${id}/openapi${query({ version })}`),

  newVersion: (kind: Kind, id: string) => request<VersionView>('POST', `${base}/${kindPath(kind)}/${id}/versions`),
  discard: (kind: Kind, id: string) => request<void>('DELETE', `${base}/${kindPath(kind)}/${id}/draft`),
  versions: (status?: string, kind?: string) => request<VersionSummary[]>('GET', `${base}/versions${query({ status, kind })}`),
  version: (id: string) => request<VersionView>('GET', `${base}/versions/${id}`),
  diff: (id: string) => request<{ kind: Kind; name: string; fromVersion: number | null; toVersion: number; changes: string[] }>(
    'GET', `${base}/versions/${id}/diff`),
  submit: (id: string, comment?: string) => request<VersionView>('POST', `${base}/versions/${id}/submit`, { comment: comment || null }),
  withdraw: (id: string) => request<VersionView>('POST', `${base}/versions/${id}/withdraw`),
  approve: (id: string, comment?: string) => request<VersionView>('POST', `${base}/versions/${id}/approve`, { comment: comment || null }),
  reject: (id: string, comment: string) => request<VersionView>('POST', `${base}/versions/${id}/reject`, { comment }),
  queue: () => request<Queue>('GET', `${base}/queue`),

  propose: (kind: Kind, canonicalId: string, discoveredIds: string[], mappingType: MappingType = 'EQUIVALENT', transformation?: string) =>
    request<MappingView[]>('POST', `${base}/mappings`, { kind, canonicalId, discoveredIds, mappingType, transformation: transformation || null }),
  approveMapping: (kind: Kind, id: string, comment?: string) =>
    request<MappingView>('POST', `${base}/mappings/${kindPath(kind)}/${id}/approve`, { comment: comment || null }),
  rejectMapping: (kind: Kind, id: string, comment: string) =>
    request<MappingView>('POST', `${base}/mappings/${kindPath(kind)}/${id}/reject`, { comment }),
  removeMapping: (kind: Kind, id: string) => request<void>('DELETE', `${base}/mappings/${kindPath(kind)}/${id}`),
  mappingsOfDiscovered: (kind: Kind, id: string) => request<MappingView[]>('GET', `${base}/discovered/${kindPath(kind)}/${id}/mappings`),

  references: (projectId: string) => request<ReferenceView[]>('GET', `/api/projects/${projectId}/canonical-objects`),
  use: (projectId: string, canonicalObjectId: string, version?: number | null) =>
    request<UseResult>('POST', `/api/projects/${projectId}/canonical-objects`, { canonicalObjectId, version: version ?? null }),
  updateReference: (projectId: string, referenceId: string, force = false, version?: number | null) =>
    request<UseResult>('POST', `/api/projects/${projectId}/canonical-objects/${referenceId}/update`, { version: version ?? null, force }),
  unlink: (projectId: string, referenceId: string) => request<void>('DELETE', `/api/projects/${projectId}/canonical-objects/${referenceId}`),
  useFields: (projectId: string, canonicalFieldIds: string[]) =>
    request<UseFieldsResult>('POST', `/api/projects/${projectId}/canonical-fields`, { canonicalFieldIds }),
  updateFieldCopy: (projectId: string, fieldDefinitionId: string, force = false) =>
    request<FieldDefinition>('POST', `/api/projects/${projectId}/canonical-fields/${fieldDefinitionId}/update`, { force }),
  unlinkFieldCopy: (projectId: string, fieldDefinitionId: string) =>
    request<void>('DELETE', `/api/projects/${projectId}/canonical-fields/${fieldDefinitionId}`),
}

export const registryKeys = {
  all: ['canonical'] as const,
  domains: ['canonical', 'domains'] as const,
  list: (kind: Kind, f: ListFilter) => ['canonical', kind, 'list', f] as const,
  detail: (kind: Kind, id: string) => ['canonical', kind, id] as const,
  versions: (status?: string, kind?: string) => ['canonical', 'versions', status ?? '', kind ?? ''] as const,
  diff: (id: string) => ['canonical', 'diff', id] as const,
  queue: ['canonical', 'queue'] as const,
  openApi: (id: string, version?: number | null) => ['canonical', 'openapi', id, version ?? 'current'] as const,
  references: (projectId: string) => ['canonical', 'references', projectId] as const,
  discovered: (kind: Kind, id: string) => ['canonical', 'discovered', kind, id] as const,
}

export const VERSION_STATUS_LABEL: Record<VersionStatus, string> = {
  DRAFT: 'Draft', SUBMITTED: 'Waiting for approval', REJECTED: 'Rejected', APPROVED: 'Approved', SUPERSEDED: 'Superseded',
}
