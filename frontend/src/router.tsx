import { ErrorMappingPage } from './pages/ErrorMappingPage'
import { createBrowserRouter } from 'react-router'
import { AppShell } from './components/AppShell'
import { HomePage } from './pages/HomePage'
import { GuidePage } from './pages/GuidePage'
import { ProjectLayout } from './pages/ProjectLayout'
import { ProjectPage } from './pages/ProjectPage'
import { EndpointPage } from './pages/EndpointPage'
import { PayloadPage } from './pages/PayloadPage'
import { OutputPage } from './pages/OutputPage'
import { InventoryPage } from './pages/InventoryPage'
import { ErrorCodesPage } from './pages/ErrorCodesPage'
import { FieldInventoryPage } from './pages/FieldInventoryPage'
import { CapabilitiesPage } from './pages/CapabilitiesPage'
import { CapabilityImportPage } from './pages/CapabilityImportPage'
import { ReportsPage } from './pages/ReportsPage'
import { CapabilityMapPage } from './pages/CapabilityMapPage'
import { EndpointsPage } from './pages/EndpointsPage'
import { ChangesPage } from './pages/ChangesPage'
import { FlowsPage } from './pages/FlowsPage'
import { DatabasePage } from './pages/DatabasePage'
import { AdminPage } from './pages/AdminPage'
import { AuthGate } from './components/auth/AuthGate'
import { IntelLayout } from './pages/intel/IntelLayout'
import { DashboardPage, ImpactPage, LineagePage } from './pages/intel/LineagePages'
import { RepositoriesPage } from './pages/intel/RepositoriesPage'
import { RepositoryDetailPage, ScansPage } from './pages/intel/ScansPage'
import { DiscoveredFieldPage, DiscoveredFieldsPage, DiscoveredObjectPage, DiscoveredObjectsPage } from './pages/intel/InventoryPages'
import {
  DuplicatesPage, FieldCandidatePage, FieldSimilarityPage, ObjectCandidatePage, ObjectSimilarityPage, WorkbenchPage,
} from './pages/intel/AnalysisPages'
import {
  ApprovalQueuePage, CanonicalSelectorPage, DomainsPage, RegistryDetailPage, RegistryListPage, VersionsPage,
} from './pages/intel/RegistryPages'

export const routes = [
  {
    path: '/',
    element: <AuthGate><AppShell /></AuthGate>,
    children: [
      { index: true, element: <HomePage /> },
      { path: 'guide/:guideId?', element: <GuidePage /> },
      { path: 'reports/:reportId?', element: <ReportsPage /> },
      { path: 'capability-map/:view?', element: <CapabilityMapPage /> },
      { path: 'changes/:changeId?', element: <ChangesPage /> },
      { path: 'admin/:tab?', element: <AdminPage /> },
      {
        path: 'intel',
        element: <IntelLayout />,
        children: [
          { index: true, element: <DashboardPage /> },
          { path: 'repositories', element: <RepositoriesPage /> },
          { path: 'repositories/:repositoryId', element: <RepositoryDetailPage /> },
          { path: 'scans/:scanId?', element: <ScansPage /> },
          { path: 'objects', element: <DiscoveredObjectsPage /> },
          { path: 'objects/:objectId', element: <DiscoveredObjectPage /> },
          { path: 'fields', element: <DiscoveredFieldsPage /> },
          { path: 'fields/:fieldId', element: <DiscoveredFieldPage /> },
          { path: 'analysis/fields', element: <FieldSimilarityPage /> },
          { path: 'analysis/fields/:candidateId', element: <FieldCandidatePage /> },
          { path: 'analysis/objects', element: <ObjectSimilarityPage /> },
          { path: 'analysis/objects/:candidateId', element: <ObjectCandidatePage /> },
          { path: 'analysis/duplicates', element: <DuplicatesPage /> },
          { path: 'workbench/:objectId?', element: <WorkbenchPage /> },
          { path: 'approvals', element: <ApprovalQueuePage /> },
          { path: 'registry/domains', element: <DomainsPage /> },
          { path: 'registry/fields', element: <RegistryListPage kind="FIELD" key="fields" /> },
          { path: 'registry/fields/:id', element: <RegistryDetailPage kind="FIELD" key="field" /> },
          { path: 'registry/objects', element: <RegistryListPage kind="OBJECT" key="objects" /> },
          { path: 'registry/objects/:id', element: <RegistryDetailPage kind="OBJECT" key="object" /> },
          { path: 'registry/versions', element: <VersionsPage /> },
          { path: 'selector', element: <CanonicalSelectorPage /> },
          { path: 'lineage/objects', element: <LineagePage mode="objects" key="objects" /> },
          { path: 'lineage/fields', element: <LineagePage mode="fields" key="fields" /> },
          { path: 'impact', element: <ImpactPage /> },
        ],
      },
      {
        path: 'projects/:projectId',
        element: <ProjectLayout />,
        children: [
          { index: true, element: <ProjectPage /> },
          { path: 'endpoints', element: <EndpointsPage /> },
          { path: 'endpoints/:endpointId/:tab?', element: <EndpointPage /> },
          { path: 'payloads/:payloadId', element: <PayloadPage /> },
          { path: 'inventory', element: <InventoryPage /> },
          { path: 'errors', element: <ErrorCodesPage /> },
          { path: 'error-mapping', element: <ErrorMappingPage /> },
          { path: 'fields', element: <FieldInventoryPage /> },
          { path: 'capabilities', element: <CapabilitiesPage /> },
          { path: 'flows/:flowId?', element: <FlowsPage /> },
          { path: 'database/:tab?/:itemId?', element: <DatabasePage /> },
          { path: 'capabilities/imports/:importId', element: <CapabilityImportPage /> },
          { path: 'spec', element: <OutputPage view="spec" /> },
          { path: 'code', element: <OutputPage view="code" /> },
          { path: 'diagrams', element: <OutputPage view="diagrams" /> },
        ],
      },
    ],
  },
]

export const router = createBrowserRouter(routes)
