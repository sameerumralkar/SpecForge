import { beforeEach, describe, expect, it, vi } from 'vitest'
import { screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { api } from '../api/client'
import type { ProjectVersions, VersionHistoryEntry } from '../api/types'
import { VersionChip } from '../components/versions/VersionChip'
import { renderWithProviders } from './render'

const VERSIONS: ProjectVersions = {
  liveProjectId: 'p', workingCopy: false,
  items: [
    { kind: 'ENDPOINT', key: 'pay', version: 3, removed: false, changedAt: '2026-11-01T10:00:00Z', changedBy: 'maya', changeId: 'ch9', note: 'Refunds (approved by chen)' },
    { kind: 'ERROR_CODE', key: 'OLD-1', version: 2, removed: true, changedAt: '2026-11-01T10:00:00Z', changedBy: 'maya', changeId: null, note: null },
  ],
}
const HISTORY: VersionHistoryEntry[] = [
  { version: 3, removed: false, changedAt: '2026-11-01T10:00:00Z', changedBy: 'maya', changeId: 'ch9', note: 'Refunds (approved by chen)', content: { name: 'pay', summary: 'Pay or refund' } },
  { version: 2, removed: false, changedAt: '2026-10-01T10:00:00Z', changedBy: 'maya', changeId: null, note: null, content: { name: 'pay', summary: 'Pay' } },
  { version: 1, removed: false, changedAt: '2026-09-01T10:00:00Z', changedBy: 'SpecForge', changeId: null, note: 'first version', content: { name: 'pay' } },
]

describe('Item versions', () => {
  beforeEach(() => vi.restoreAllMocks())

  it('shows the current version, and the history with what each version changed', async () => {
    const user = userEvent.setup()
    vi.spyOn(api, 'versionHistory').mockResolvedValue(HISTORY)
    renderWithProviders(<VersionChip projectId="p" kind="ENDPOINT" itemKey="pay" />, [[['projects', 'p', 'versions'], VERSIONS]])
    await user.click(screen.getByRole('button', { name: 'Version 3' }))
    const versions = await screen.findByRole('list', { name: 'Versions' })
    expect(within(versions).getByText('Version 3 · current')).toBeInTheDocument()
    expect(within(versions).getByText(/first version/)).toBeInTheDocument()
    expect(screen.getByText('Version 2 → 3')).toBeInTheDocument()
    const diff = await screen.findByLabelText('Diff')
    expect(within(diff).getByText(/Pay or refund/)).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Open the change' })).toBeInTheDocument()
    await user.click(within(versions).getByText('Version 1'))
    expect(screen.getByText('Version 1: first version')).toBeInTheDocument()
  })

  it('shows nothing for a removed item, and "new" for one not live yet in a working copy', () => {
    const { unmount } = renderWithProviders(<VersionChip projectId="p" kind="ERROR_CODE" itemKey="OLD-1" />, [[['projects', 'p', 'versions'], VERSIONS]])
    expect(screen.queryByRole('button')).not.toBeInTheDocument()
    unmount()
    renderWithProviders(<VersionChip projectId="d" kind="OBJECT" itemKey="Refund" />, [[['projects', 'd', 'versions'], { ...VERSIONS, workingCopy: true }]])
    expect(screen.getByText('new')).toBeInTheDocument()
  })
})
