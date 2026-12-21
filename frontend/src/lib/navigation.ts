import type { Feature } from '../api/types'

/**
 * SpecForge's areas, as the top bar shows them and as each area's side navigation lists them:
 * Design (projects), Discover (what the current repositories define), Shared Library (the library's inventories and
 * the canonical definitions) and Insights (dashboards, maps, reports, lineage).
 */
export type SectionId = 'design' | 'discover' | 'library' | 'insights'

export interface NavItem {
  label: string
  to: string
  /** Shown only with this feature. */
  need?: Feature
  /** A one-line hint, shown in the top bar's menus. */
  hint?: string
}

export interface NavGroup {
  group: string
  items: NavItem[]
}

export interface Section {
  id: SectionId
  label: string
  hint: string
  groups: NavGroup[]
}

/** The sections, with the shared library's pages when its project is known. */
export function sections(libraryId?: string | null): Section[] {
  const lib = libraryId ? `/projects/${libraryId}` : null
  return [
    {
      id: 'design', label: 'Design', hint: 'Your projects: capabilities, endpoints, objects, specs and code',
      groups: [{
        group: 'Design', items: [
          { label: 'All projects', to: '/', hint: 'Quick access to a project\'s capabilities, endpoints and inventories' },
          { label: 'Canonical object selector', to: '/intel/selector', hint: 'Use approved canonical objects in a project' },
        ],
      }],
    },
    {
      id: 'discover', label: 'Discover', hint: 'What your current repositories define, and how it compares',
      groups: [
        {
          group: 'Repositories', items: [
            { label: 'Repositories', to: '/intel/repositories', need: 'INTEL_VIEW', hint: 'Register and scan repositories' },
            { label: 'Scan history', to: '/intel/scans', need: 'INTEL_VIEW' },
            { label: 'Discovered objects', to: '/intel/objects', need: 'INTEL_VIEW' },
            { label: 'Discovered fields', to: '/intel/fields', need: 'INTEL_VIEW' },
          ],
        },
        {
          group: 'Semantic analysis', items: [
            { label: 'Field similarity', to: '/intel/analysis/fields', need: 'INTEL_VIEW' },
            { label: 'Object similarity', to: '/intel/analysis/objects', need: 'INTEL_VIEW' },
            { label: 'Duplicate candidates', to: '/intel/analysis/duplicates', need: 'INTEL_VIEW' },
          ],
        },
        {
          group: 'Standardization', items: [
            { label: 'Review workbench', to: '/intel/workbench', need: 'INTEL_VIEW', hint: 'Turn what was found into canonical drafts' },
          ],
        },
      ],
    },
    {
      id: 'library', label: 'Shared Library', hint: 'Reusable fields, objects and error codes, and the canonical definitions',
      groups: [
        ...(lib ? [{
          group: 'Library', items: [
            { label: 'Library overview', to: lib },
            { label: 'Field inventory', to: `${lib}/fields` },
            { label: 'Object inventory', to: `${lib}/inventory` },
            { label: 'Error codes', to: `${lib}/errors` },
          ],
        }] : []),
        {
          group: 'Canonical definitions', items: [
            { label: 'Canonical fields', to: '/intel/registry/fields', hint: 'Every canonical field, with its status' },
            { label: 'Canonical objects', to: '/intel/registry/objects', hint: 'Every canonical object, with its status' },
            { label: 'Business domains', to: '/intel/registry/domains' },
            { label: 'Versions', to: '/intel/registry/versions' },
            { label: 'Approval queue', to: '/intel/approvals', hint: 'Canonical definitions waiting for approval' },
          ],
        },
      ],
    },
    {
      id: 'insights', label: 'Insights', hint: 'Dashboards, maps, reports and lineage',
      groups: [
        { group: 'Overview', items: [{ label: 'Dashboard', to: '/intel', need: 'INTEL_VIEW', hint: 'Repositories, standardization and reuse' }] },
        {
          group: 'Projects', items: [
            { label: 'Capability map', to: '/capability-map', hint: 'From an L1 capability down to fields, and back up' },
            { label: 'Reports', to: '/reports', need: 'REPORTS_VIEW', hint: 'Projects, endpoints, objects and fields across projects' },
          ],
        },
        {
          group: 'Lineage', items: [
            { label: 'Object lineage', to: '/intel/lineage/objects', need: 'INTEL_VIEW' },
            { label: 'Field lineage', to: '/intel/lineage/fields', need: 'INTEL_VIEW' },
            { label: 'Impact analysis', to: '/intel/impact', need: 'INTEL_VIEW' },
          ],
        },
      ],
    },
  ]
}

/** A section's groups and items with only what the person may see; groups left empty go. */
export function visible(section: Section, can: (f: Feature) => boolean): NavGroup[] {
  return section.groups
    .map((g) => ({ ...g, items: g.items.filter((i) => !i.need || can(i.need)) }))
    .filter((g) => g.items.length > 0)
}

/** Which section a page belongs to, or null (changes, administration, the guide). */
export function sectionOf(pathname: string, libraryId?: string | null): SectionId | null {
  const path = pathname.replace(/\/+$/, '') || '/'
  if (libraryId && (path === `/projects/${libraryId}` || path.startsWith(`/projects/${libraryId}/`))) return 'library'
  if (path === '/' || path.startsWith('/projects/')) return 'design'
  if (path.startsWith('/intel/registry') || path.startsWith('/intel/approvals')) return 'library'
  if (path.startsWith('/intel/selector')) return 'design'
  if (path === '/intel' || path.startsWith('/intel/lineage') || path.startsWith('/intel/impact')
    || path.startsWith('/capability-map') || path.startsWith('/reports')) return 'insights'
  if (path.startsWith('/intel/')) return 'discover'
  return null
}
