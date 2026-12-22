import { request } from './client'
import type { FieldView, Page } from './intel'

// ---- semantic analysis and standardization review

export type CandidateStatus = 'OPEN' | 'ACCEPTED' | 'REJECTED'
export type Confidence = 'HIGH' | 'MEDIUM' | 'LOW' | 'MANUAL'
export type Classification = 'EXACT_DUPLICATE' | 'SEMANTICALLY_EQUIVALENT' | 'STRUCTURALLY_SIMILAR' | 'PARTIAL_OVERLAP' | 'RELATED'
  | 'NOT_EQUIVALENT'
export type Decision = 'ACCEPT' | 'REJECT' | 'REOPEN'

export interface AnalysisRun {
  id: string
  status: 'QUEUED' | 'RUNNING' | 'SUCCEEDED' | 'FAILED'
  requestedBy: string | null
  requestedAt: string
  startedAt: string | null
  finishedAt: string | null
  fieldsCompared: number
  pairsEvaluated: number
  fieldCandidates: number
  objectCandidates: number
  resurfaced: number
  message: string | null
}

/** The stored analysis, and whether scans since have changed what it compared (nothing is run to find out). */
export interface AnalysisStatus {
  latest: AnalysisRun | null
  lastSucceeded: AnalysisRun | null
  outOfDate: boolean
  scansSince: number
  repositories: string[]
  /** The server runs it after each scan that changed the inventory (specforge.intel.analyse-after-scan). */
  runsAfterScans: boolean
}

export interface FieldSide {
  fieldId: string
  name: string
  dataType: string
  normalizedType: string
  objectId: string
  objectName: string | null
  repositoryId: string
  repositoryName: string | null
  path: string | null
  removed: boolean
}

export interface FieldCandidateRow {
  id: string
  source: FieldSide
  target: FieldSide
  proposedCanonicalName: string | null
  score: number
  confidence: Confidence
  conflicts: string[]
  status: CandidateStatus
  statusNote: string | null
  decidedBy: string | null
  decidedAt: string | null
}

/** One factor of a comparison: its score (null: no evidence either way), its weight in the total, and why. */
export interface Evidence {
  factor: string
  score: number | null
  weight: number
  detail: string
}

export interface DecisionView {
  id: string
  subjectType: string
  decision: string
  comment: string | null
  decidedBy: string | null
  decidedAt: string
  evidenceChangedSince: boolean
}

export interface FieldCandidateDetail {
  candidate: FieldCandidateRow
  sourceField: FieldView | null
  targetField: FieldView | null
  evidence: Evidence[]
  decisions: DecisionView[]
}

export interface ObjectSide {
  objectId: string
  name: string
  objectType: string
  technology: string
  repositoryId: string
  repositoryName: string | null
  path: string | null
  domain: string | null
  fields: number
  removed: boolean
}

export interface ObjectCandidateRow {
  id: string
  source: ObjectSide
  target: ObjectSide
  classification: Classification
  score: number
  consolidate: boolean
  recommendation: string
  matched: number
  onlySource: number
  onlyTarget: number
  conflicts: number
  status: CandidateStatus
  statusNote: string | null
  decidedBy: string | null
  decidedAt: string | null
}

export interface FieldPair {
  sourceFieldId: string
  source: string
  targetFieldId: string
  target: string
  score: number
  confidence: string
  conflicts: string[]
}

export interface ObjectCandidateDetail {
  candidate: ObjectCandidateRow
  matched: FieldPair[]
  onlySource: string[]
  onlyTarget: string[]
  conflicts: string[]
  evidence: Evidence[]
  decisions: DecisionView[]
}

/** One line of the duplicates tree: a group without its members. */
export interface DuplicateSummary {
  key: string
  proposedCanonicalName: string
  fields: number
  repositories: number
  weakestConfidence: string
  open: number
  accepted: number
}

export interface DuplicateDetail {
  group: DuplicateSummary
  repositories: { repositoryId: string; repositoryName: string | null; members: FieldSide[] }[]
}

export interface DuplicateGroup {
  key: string
  proposedCanonicalName: string
  members: FieldSide[]
  repositories: number
  weakestConfidence: string
  open: number
  accepted: number
}

export interface ProposedField {
  proposedCanonicalName: string
  normalizedType: string
  sources: FieldSide[]
  conflicts: string[]
}

export interface Workbench {
  object: ObjectSide
  fields: FieldView[]
  proposedNames: Record<string, string>
  comparisons: ObjectCandidateRow[]
  proposal: { name: string; basedOn: ObjectSide[]; fields: ProposedField[]; notes: string[] }
}

export interface CandidateFilter {
  q?: string
  confidence?: string
  classification?: string
  status?: string
  repositoryId?: string
  includeRemoved?: boolean
  page?: number
  size?: number
}

function query(filter: object): string {
  const q = new URLSearchParams()
  Object.entries(filter).forEach(([k, v]) => { if (v !== undefined && v !== null && v !== '') q.set(k, String(v)) })
  return q.size ? `?${q}` : ''
}

const base = '/api/intel/analysis'

export const analysis = {
  run: () => request<AnalysisRun>('POST', `${base}/runs`),
  runs: () => request<AnalysisRun[]>('GET', `${base}/runs`),
  status: () => request<AnalysisStatus>('GET', `${base}/status`),
  fieldCandidates: (f: CandidateFilter) => request<Page<FieldCandidateRow>>('GET', `${base}/field-candidates${query(f)}`),
  fieldCandidate: (id: string) => request<FieldCandidateDetail>('GET', `${base}/field-candidates/${id}`),
  decideField: (id: string, decision: Decision, comment?: string) =>
    request<FieldCandidateDetail>('POST', `${base}/field-candidates/${id}/decision`, { decision, comment: comment || null }),
  merge: (fieldIds: string[], comment?: string) => request<FieldCandidateRow[]>('POST', `${base}/field-merges`, { fieldIds, comment: comment || null }),
  objectCandidates: (f: CandidateFilter) => request<Page<ObjectCandidateRow>>('GET', `${base}/object-candidates${query(f)}`),
  objectCandidate: (id: string) => request<ObjectCandidateDetail>('GET', `${base}/object-candidates/${id}`),
  decideObject: (id: string, decision: Decision, comment?: string) =>
    request<ObjectCandidateDetail>('POST', `${base}/object-candidates/${id}/decision`, { decision, comment: comment || null }),
  duplicates: (repositoryId?: string) => request<DuplicateGroup[]>('GET', `${base}/duplicates${query({ repositoryId })}`),
  duplicateGroups: (f: { repositoryId?: string; crossRepository?: boolean; q?: string; page?: number; size?: number }) =>
    request<Page<DuplicateSummary>>('GET', `${base}/duplicate-groups${query(f)}`),
  duplicateGroup: (key: string) => request<DuplicateDetail>('GET', `${base}/duplicate-groups/${encodeURIComponent(key)}`),
  workbench: (objectId: string) => request<Workbench>('GET', `${base}/workbench/${objectId}`),
}

export const analysisKeys = {
  all: ['intel', 'analysis'] as const,
  runs: ['intel', 'analysis', 'runs'] as const,
  status: ['intel', 'analysis', 'status'] as const,
  fieldCandidates: (f: CandidateFilter) => ['intel', 'analysis', 'field-candidates', f] as const,
  fieldCandidate: (id: string) => ['intel', 'analysis', 'field-candidate', id] as const,
  objectCandidates: (f: CandidateFilter) => ['intel', 'analysis', 'object-candidates', f] as const,
  objectCandidate: (id: string) => ['intel', 'analysis', 'object-candidate', id] as const,
  duplicates: (repositoryId?: string) => ['intel', 'analysis', 'duplicates', repositoryId ?? 'all'] as const,
  duplicateGroups: (f: object) => ['intel', 'analysis', 'duplicate-groups', f] as const,
  duplicateGroup: (key: string) => ['intel', 'analysis', 'duplicate-group', key] as const,
  workbench: (objectId: string) => ['intel', 'analysis', 'workbench', objectId] as const,
}

export const CLASSIFICATION_LABEL: Record<Classification, string> = {
  EXACT_DUPLICATE: 'Exact duplicate',
  SEMANTICALLY_EQUIVALENT: 'Semantically equivalent',
  STRUCTURALLY_SIMILAR: 'Structurally similar',
  PARTIAL_OVERLAP: 'Partial overlap',
  RELATED: 'Related',
  NOT_EQUIVALENT: 'Not equivalent',
}
