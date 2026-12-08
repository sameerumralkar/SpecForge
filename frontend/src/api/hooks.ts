import { useQuery, useQueryClient } from '@tanstack/react-query'
import { api } from './client'
import type { ReportId, SnapshotKind } from './types'

export const keys = {
  meta: ['meta'] as const,
  projects: ['projects'] as const,
  project: (id: string) => ['projects', id] as const,
  payloads: (projectId: string) => ['projects', projectId, 'payloads'] as const,
  endpoints: (projectId: string) => ['projects', projectId, 'endpoints'] as const,
  errorCodes: (projectId: string) => ['projects', projectId, 'error-codes'] as const,
  fieldDefinitions: (projectId: string) => ['projects', projectId, 'field-definitions'] as const,
  capabilities: (projectId: string) => ['projects', projectId, 'capabilities'] as const,
  rules: (projectId: string, endpointId: string) => ['projects', projectId, 'endpoints', endpointId, 'rules'] as const,
  specs: (projectId: string) => ['projects', projectId, 'specs'] as const,
  code: (projectId: string) => ['projects', projectId, 'code'] as const,
  diagrams: (projectId: string) => ['projects', projectId, 'diagrams'] as const,
  snapshots: (projectId: string, kind: string) => ['projects', projectId, 'snapshots', kind] as const,
  diff: (projectId: string, snapshotId: string) => ['projects', projectId, 'diff', snapshotId] as const,
  dependencies: (projectId: string, endpointId: string) => ['projects', projectId, 'endpoints', endpointId, 'dependencies'] as const,
  codeLibraries: (projectId: string) => ['projects', projectId, 'code-libraries'] as const,
}

/** What an endpoint depends on; refetched each time it is shown, since any part of the project can change it. */
export const useDependencies = (projectId: string, endpointId: string) =>
  useQuery({ queryKey: keys.dependencies(projectId, endpointId), queryFn: () => api.dependencies(projectId, endpointId), staleTime: 0 })

/** The libraries of the generated code. */
export const useCodeLibraries = (projectId: string) =>
  useQuery({ queryKey: keys.codeLibraries(projectId), queryFn: () => api.codeLibraries(projectId), staleTime: 0 })

/** A report; refetched whenever it is opened, so it shows the saved projects as they are now. */
export const useReport = <R extends ReportId>(report: R, projectId?: string, enabled = true) =>
  useQuery({ queryKey: ['reports', report, projectId ?? 'all'], queryFn: () => api.report(report, projectId), staleTime: 0, enabled })

/** The capability map of one project, for walking it down (capability → fields) and up (field → capability). */
export const useCapabilityMap = (projectId: string | undefined) =>
  useQuery({ queryKey: ['reports', 'map', projectId ?? ''], queryFn: () => api.capabilityMap(projectId!), enabled: !!projectId, staleTime: 0 })

/** The shared library: its project id, counts and uses. */
export const useLibrary = () => useQuery({ queryKey: ['library'], queryFn: api.library })

/** Who is signed in, and how sign-in works here. */
export const useMe = () => useQuery({ queryKey: ['me'], queryFn: api.me, staleTime: 60_000 })
/** Channel, Segment and Entity values (for picking, and for admins to manage). */
export const useReferenceData = () => useQuery({ queryKey: ['reference-data'], queryFn: api.referenceData, staleTime: 60_000 })
/** Open changes (being worked on or waiting for approval), or all. */
export const useChanges = (scope: 'open' | 'all' = 'open', enabled = true) =>
  useQuery({ queryKey: ['changes', scope], queryFn: () => api.changes(scope), enabled, staleTime: 15_000 })
export const useChange = (id: string) => useQuery({ queryKey: ['changes', 'one', id], queryFn: () => api.change(id), staleTime: 0 })

/** The current version of every capability, endpoint, object, field and error code of a project (of its live project, for a working copy). */
export const useVersions = (projectId: string | undefined) =>
  useQuery({ queryKey: ['projects', projectId ?? '', 'versions'], queryFn: () => api.versions(projectId!), enabled: !!projectId, staleTime: 0 })

/** A project's flows: journeys across its APIs, each drawn as one sequence diagram. */
export const useFlows = (projectId: string | undefined) =>
  useQuery({ queryKey: ['projects', projectId ?? '', 'flows'], queryFn: () => api.flows(projectId!), enabled: !!projectId })

/** The project's database design: tables, views, the database used, and problems across it. */
export const useDatabase = (projectId: string | undefined) =>
  useQuery({ queryKey: ['projects', projectId ?? '', 'database'], queryFn: () => api.database(projectId!), enabled: !!projectId })

export const useMeta = () => useQuery({ queryKey: keys.meta, queryFn: api.meta, staleTime: Infinity })
export const useProjects = () => useQuery({ queryKey: keys.projects, queryFn: api.projects })
export const useProject = (id: string) => useQuery({ queryKey: keys.project(id), queryFn: () => api.project(id) })
export const usePayloads = (projectId: string) =>
  useQuery({ queryKey: keys.payloads(projectId), queryFn: () => api.payloads(projectId) })
export const useEndpoints = (projectId: string) =>
  useQuery({ queryKey: keys.endpoints(projectId), queryFn: () => api.endpoints(projectId) })
/** The project's error-code inventory; not fetched without a project. */
export const useCapabilities = (projectId: string | undefined) =>
  useQuery({ queryKey: keys.capabilities(projectId ?? ''), queryFn: () => api.capabilities(projectId!), enabled: !!projectId })
export const useCapabilityLevels = (projectId: string | undefined) =>
  useQuery({ queryKey: [...keys.capabilities(projectId ?? ''), 'levels'], queryFn: () => api.capabilityLevels(projectId!), enabled: !!projectId })
export const useCapabilityImports = (projectId: string | undefined) =>
  useQuery({ queryKey: [...keys.capabilities(projectId ?? ''), 'imports'], queryFn: () => api.capabilityImports(projectId!), enabled: !!projectId })
export const useCapabilityImport = (projectId: string, id: string) =>
  useQuery({ queryKey: [...keys.capabilities(projectId), 'imports', id], queryFn: () => api.capabilityImport(projectId, id) })
export const useCapabilityApis = (projectId: string, id: string | null) =>
  useQuery({ queryKey: [...keys.capabilities(projectId), id, 'apis'], queryFn: () => api.capabilityApis(projectId, id!), enabled: !!id })
export const useFieldDefinitions = (projectId: string | undefined) =>
  useQuery({ queryKey: keys.fieldDefinitions(projectId ?? ''), queryFn: () => api.fieldDefinitions(projectId!), enabled: !!projectId })
export const useErrorCodes = (projectId: string | undefined) =>
  useQuery({ queryKey: keys.errorCodes(projectId ?? ''), queryFn: () => api.errorCodes(projectId!), enabled: !!projectId })
export const useRuleChain = (projectId: string, endpointId: string) =>
  useQuery({ queryKey: keys.rules(projectId, endpointId), queryFn: () => api.ruleChain(projectId, endpointId) })

/** The generated specs; refreshed with everything else in the project after each save. */
export const useSpecs = (projectId: string, enabled = true) =>
  useQuery({ queryKey: keys.specs(projectId), queryFn: () => api.specs(projectId), enabled, placeholderData: (previous) => previous })

/** The generated Maven project; only fetched while something shows it. */
export const useCode = (projectId: string, enabled: boolean) =>
  useQuery({ queryKey: keys.code(projectId), queryFn: () => api.code(projectId), enabled, placeholderData: (previous) => previous })

/** The project's diagrams in Mermaid and PlantUML; only fetched while something shows them. */
export const useDiagrams = (projectId: string, enabled: boolean) =>
  useQuery({ queryKey: keys.diagrams(projectId), queryFn: () => api.diagrams(projectId), enabled, placeholderData: (previous) => previous })

/** Saved generations of one kind, newest first. */
export const useSnapshots = (projectId: string, kind: SnapshotKind) =>
  useQuery({ queryKey: keys.snapshots(projectId, kind), queryFn: () => api.snapshots(projectId, kind) })

/** The current output compared with a snapshot; refreshed with the project like everything else. */
export const useDiff = (projectId: string, snapshotId: string | null) =>
  useQuery({ queryKey: keys.diff(projectId, snapshotId ?? ''), queryFn: () => api.diff(projectId, snapshotId!), enabled: !!snapshotId })

/**
 * Anything can change many things at once (a payload rename shows in endpoints and rule summaries),
 * so after a change we refresh everything under the project. The data is small.
 */
export function useRefreshProject() {
  const client = useQueryClient()
  return (projectId: string) =>
    Promise.all([
      client.invalidateQueries({ queryKey: keys.projects, exact: true }),
      client.invalidateQueries({ queryKey: keys.project(projectId) }),
    ])
}
