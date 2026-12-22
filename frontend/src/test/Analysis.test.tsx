import { beforeEach, describe, expect, it, vi } from 'vitest'
import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { Route, Routes } from 'react-router'
import {
  analysis, type FieldCandidateDetail, type FieldCandidateRow, type FieldSide, type ObjectCandidateDetail, type ObjectSide, type Workbench,
} from '../api/analysis'
import { intel } from '../api/intel'
import { IntelLayout } from '../pages/intel/IntelLayout'
import {
  DuplicatesPage, FieldCandidatePage, FieldSimilarityPage, ObjectSimilarityPage, WorkbenchPage,
} from '../pages/intel/AnalysisPages'
import { renderWithProviders } from './render'

const side = (fieldId: string, name: string, objectName: string, repositoryName: string): FieldSide => ({
  fieldId, name, dataType: 'String', normalizedType: 'STRING', objectId: `o-${objectName}`, objectName, repositoryId: `r-${repositoryName}`,
  repositoryName, path: `${objectName}.java`, removed: false,
})

const ROW: FieldCandidateRow = {
  id: 'c1', source: side('f1', 'customerId', 'CustomerDetails', 'java'), target: side('f2', 'custId', 'CustomerProfile', 'openapi'),
  proposedCanonicalName: 'customerId', score: 0.95, confidence: 'HIGH', conflicts: [], status: 'OPEN', statusNote: null, decidedBy: null, decidedAt: null,
}

const DETAIL: FieldCandidateDetail = {
  candidate: { ...ROW, statusNote: 'Back for review: the source changed since it was rejected on 2026-12-14.' },
  sourceField: null, targetField: null,
  evidence: [
    { factor: 'name', score: 1, weight: 0.4, detail: 'customer identifier in both, once abbreviations are written out' },
    { factor: 'usage', score: null, weight: 0.03, detail: 'not known for both' },
  ],
  decisions: [{ id: 'd1', subjectType: 'FIELD_CANDIDATE', decision: 'REJECT', comment: 'CIF vs profile key', decidedBy: 'maker', decidedAt: '2026-12-14T10:00:00Z',
    evidenceChangedSince: true }],
}

const obj = (objectId: string, name: string, repositoryName: string): ObjectSide => ({
  objectId, name, objectType: 'JAVA_CLASS', technology: 'JAVA', repositoryId: `r-${repositoryName}`, repositoryName, path: `${name}.java`, domain: 'customer',
  fields: 9, removed: false,
})

const OBJECT_DETAIL: ObjectCandidateDetail = {
  candidate: { id: 'oc1', source: obj('o1', 'CustomerDetails', 'java'), target: obj('o2', 'CustomerProfile', 'openapi'), classification: 'PARTIAL_OVERLAP',
    score: 0.7, consolidate: false, recommendation: 'Overlapping: standardize the 6 shared fields as canonical fields, and keep the objects apart.',
    matched: 1, onlySource: 1, onlyTarget: 0, conflicts: 0, status: 'OPEN', statusNote: null, decidedBy: null, decidedAt: null },
  matched: [{ sourceFieldId: 'f1', source: 'customerId', targetFieldId: 'f2', target: 'custId', score: 0.95, confidence: 'HIGH', conflicts: [] }],
  onlySource: ['segment'], onlyTarget: [], conflicts: [], evidence: [], decisions: [],
}

const area = (path: string) => renderWithProviders(
  <Routes>
    <Route path="/intel" element={<IntelLayout />}>
      <Route path="analysis/fields" element={<FieldSimilarityPage />} />
      <Route path="analysis/fields/:candidateId" element={<FieldCandidatePage />} />
      <Route path="analysis/objects" element={<ObjectSimilarityPage />} />
      <Route path="analysis/duplicates" element={<DuplicatesPage />} />
      <Route path="workbench/:objectId?" element={<WorkbenchPage />} />
    </Route>
  </Routes>, [], path)

const RUN = { id: 'run1', status: 'SUCCEEDED' as const, requestedBy: 'admin', requestedAt: '2026-12-15T10:00:00Z',
  startedAt: '2026-12-15T10:00:00Z', finishedAt: '2026-12-15T10:00:01Z', fieldsCompared: 71, pairsEvaluated: 373, fieldCandidates: 149,
  objectCandidates: 20, resurfaced: 0, message: '71 fields compared in 373 pairs' }

describe('Semantic analysis and review', () => {
  beforeEach(() => {
    vi.restoreAllMocks()
    vi.spyOn(intel, 'repositories').mockResolvedValue([])
    vi.spyOn(analysis, 'status').mockResolvedValue({ latest: RUN, lastSucceeded: RUN, outOfDate: false, scansSince: 0, repositories: [], runsAfterScans: false })
  })

  it('lists field candidates to review, filters in the address, and runs the analysis', async () => {
    const user = userEvent.setup()
    const list = vi.spyOn(analysis, 'fieldCandidates').mockResolvedValue({ items: [ROW], total: 1, page: 0, size: 50 })
    const run = vi.spyOn(analysis, 'run').mockResolvedValue({ id: 'run2', status: 'QUEUED' } as never)
    area('/intel/analysis/fields')
    const table = await screen.findByRole('table', { name: 'Field candidates' })
    expect(await within(table).findByText('custId')).toBeInTheDocument()
    expect(within(table).getByText('High confidence')).toBeInTheDocument()
    expect(list).toHaveBeenLastCalledWith(expect.objectContaining({ status: 'OPEN' }))
    expect(screen.getByText(/71 fields compared/)).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Run analysis' }))
    expect(run).toHaveBeenCalled()
    expect(screen.getByRole('navigation', { name: 'Discover' })).toHaveTextContent('Review workbench')
  })

  it('shows the stored duplicates without running the analysis, and says when scans since have changed things', async () => {
    vi.spyOn(analysis, 'status').mockResolvedValue({ latest: RUN, lastSucceeded: RUN, outOfDate: true, scansSince: 2,
      repositories: ['customer-service-java', 'crm-schemas'], runsAfterScans: false })
    const run = vi.spyOn(analysis, 'run')
    const groups = vi.spyOn(analysis, 'duplicateGroups').mockResolvedValue({ items: [], total: 0, page: 0, size: 50 })
    area('/intel/analysis/duplicates')
    expect(await screen.findByText(/Last analysed .*71 fields compared/)).toBeInTheDocument()
    expect(await screen.findByText(/2 scans since then changed what was found \(customer-service-java, crm-schemas\)/)).toBeInTheDocument()
    await waitFor(() => expect(groups).toHaveBeenCalled())
    expect(run).not.toHaveBeenCalled()
  })

  it('shows the evidence for a candidate, flags changed evidence, and records a rejection with a comment', async () => {
    const user = userEvent.setup()
    const rejected: FieldCandidateDetail = { ...DETAIL, candidate: { ...DETAIL.candidate, status: 'REJECTED', statusNote: null } }
    vi.spyOn(analysis, 'fieldCandidate').mockResolvedValueOnce(DETAIL).mockResolvedValue(rejected)
    const decide = vi.spyOn(analysis, 'decideField').mockResolvedValue(rejected)
    area('/intel/analysis/fields/c1')
    const evidence = await screen.findByRole('table', { name: 'Evidence' })
    expect(within(evidence).getByText(/in both, once abbreviations/)).toBeInTheDocument()
    expect(within(evidence).getByText('no evidence')).toBeInTheDocument()
    expect(screen.getByText(/source changed since it was rejected/)).toBeInTheDocument()
    expect(screen.getByText(/the source has changed since/)).toBeInTheDocument()
    await user.type(screen.getByLabelText('Comment (optional)'), 'still different')
    await user.click(screen.getByRole('button', { name: 'Reject' }))
    expect(decide).toHaveBeenCalledWith('c1', 'REJECT', 'still different')
    expect(await screen.findByRole('button', { name: 'Reopen' })).toBeInTheDocument()
  })

  it('classifies objects and never offers to merge them automatically', async () => {
    vi.spyOn(analysis, 'objectCandidates').mockResolvedValue({ items: [OBJECT_DETAIL.candidate], total: 1, page: 0, size: 50 })
    area('/intel/analysis/objects')
    const table = await screen.findByRole('table', { name: 'Object candidates' })
    expect(await within(table).findByText('Partial overlap')).toBeInTheDocument()
    expect(within(table).queryByText('consolidate')).not.toBeInTheDocument()
    expect(screen.getByText(/never merged automatically/)).toBeInTheDocument()
  })

  it('shows duplicates as a tree: names first, opened to repositories and fields, and accepts selected fields as one', async () => {
    const user = userEvent.setup()
    const page = vi.spyOn(analysis, 'duplicateGroups').mockResolvedValue({ items: [{ key: 'g1', proposedCanonicalName: 'emailAddress', fields: 2,
      repositories: 2, weakestConfidence: 'MEDIUM', open: 1, accepted: 0 }], total: 1, page: 0, size: 50 })
    const open = vi.spyOn(analysis, 'duplicateGroup').mockResolvedValue({
      group: { key: 'g1', proposedCanonicalName: 'emailAddress', fields: 2, repositories: 2, weakestConfidence: 'MEDIUM', open: 1, accepted: 0 },
      repositories: [
        { repositoryId: 'java', repositoryName: 'java', members: [side('e1', 'emailAddress', 'CustomerDetails', 'java')] },
        { repositoryId: 'openapi', repositoryName: 'openapi', members: [side('e2', 'emailAddr', 'CustomerProfile', 'openapi')] },
      ] })
    const merge = vi.spyOn(analysis, 'merge').mockResolvedValue([])
    area('/intel/analysis/duplicates')
    const tree = await screen.findByRole('tree', { name: 'Duplicate groups' })
    const group = within(tree).getByRole('treeitem', { name: 'emailAddress' })
    expect(group).toHaveAttribute('aria-expanded', 'false')
    // Members load only when the group is opened.
    expect(open).not.toHaveBeenCalled()
    await user.click(within(group).getByText('emailAddress'))
    expect(group).toHaveAttribute('aria-expanded', 'true')
    expect(open).toHaveBeenCalledWith('g1')
    await user.click(await within(group).findByLabelText('Select CustomerDetails.emailAddress'))
    await user.click(within(group).getByLabelText('Select CustomerProfile.emailAddr'))
    await user.click(within(group).getByRole('button', { name: /Accept selected as one/ }))
    await waitFor(() => expect(merge).toHaveBeenCalledWith(['e1', 'e2']))
    expect(page).toHaveBeenCalledWith(expect.objectContaining({ page: 0, size: 50 }))
  })

  it('shows the workbench: objects, the comparison, and the recommended canonical object', async () => {
    vi.spyOn(intel, 'objects').mockResolvedValue({ items: [{ ...OBJECT_DETAIL.candidate.source, id: 'o1', qualifiedName: null, namespace: null,
      businessDomain: 'customer', domainSource: 'INFERRED', fields: 9, removed: false } as never], total: 1, page: 0, size: 100 })
    const wb: Workbench = {
      object: obj('o1', 'CustomerDetails', 'java'), fields: [], proposedNames: {}, comparisons: [OBJECT_DETAIL.candidate],
      proposal: { name: 'CustomerDetails', basedOn: [obj('o1', 'CustomerDetails', 'java')], notes: [],
        fields: [{ proposedCanonicalName: 'customerId', normalizedType: 'STRING', sources: [ROW.source, ROW.target], conflicts: [] }] },
    }
    vi.spyOn(analysis, 'workbench').mockResolvedValue(wb)
    vi.spyOn(analysis, 'objectCandidate').mockResolvedValue(OBJECT_DETAIL)
    area('/intel/workbench/o1')
    const centre = await screen.findByRole('region', { name: 'Comparison' })
    expect(await within(centre).findByRole('table', { name: 'Matched fields' })).toHaveTextContent('custId')
    expect(within(centre).getByText('segment')).toBeInTheDocument()
    const right = screen.getByRole('region', { name: 'Canonical recommendation' })
    expect(within(right).getByText(/published after approval/)).toBeInTheDocument()
    expect(within(right).getByRole('table', { name: 'Recommended fields' })).toHaveTextContent('customerId')
  })
})
