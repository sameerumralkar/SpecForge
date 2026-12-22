import { beforeEach, describe, expect, it, vi } from 'vitest'
import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { Route, Routes } from 'react-router'
import { api, ApiError } from '../api/client'
import type { LogsView } from '../api/types'
import { AdminPage } from '../pages/AdminPage'
import { ErrorSummary } from '../components/ErrorSummary'
import { renderWithProviders } from './render'

const VIEW: LogsView = {
  available: true, file: '/srv/specforge/data/logs/specforge.log', level: 'INFO', more: false,
  entries: [
    { time: '2026-12-15T10:00:02.000+08:00', level: 'ERROR', user: 'maya', requestId: 'ab12cd34', logger: 'dev.specbuilder.api.ApiExceptionHandler',
      message: 'Unexpected error: java.lang.IllegalStateException: boom\njava.lang.IllegalStateException: boom\n\tat dev.specbuilder.X.y(X.java:1)' },
    { time: '2026-12-15T10:00:01.000+08:00', level: 'WARN', user: null, requestId: null, logger: 'dev.specbuilder.audit',
      message: 'Audit SIGN_IN_FAILED by bob: wrong password (1 in a row)' },
  ],
}

const page = () => renderWithProviders(<Routes><Route path="/admin/:tab?" element={<AdminPage />} /></Routes>, [], '/admin/logs')

describe('Administration: logs', () => {
  beforeEach(() => vi.restoreAllMocks())

  it('shows the latest entries, opens a stack trace and follows a request', async () => {
    const user = userEvent.setup()
    const logs = vi.spyOn(api, 'logs').mockResolvedValue(VIEW)
    page()
    const table = await screen.findByRole('table', { name: 'Log' })
    expect(within(table).getByText(/SIGN_IN_FAILED by bob/)).toBeInTheDocument()
    expect(within(table).queryByText(/at dev\.specbuilder\.X\.y/)).not.toBeInTheDocument()
    await user.click(within(table).getByText(/Unexpected error/))
    expect(within(table).getByText(/at dev\.specbuilder\.X\.y/)).toBeInTheDocument()

    await user.click(within(table).getByRole('button', { name: 'Follow request ab12cd34' }))
    await waitFor(() => expect(logs).toHaveBeenLastCalledWith(expect.objectContaining({ requestId: 'ab12cd34' })))
    expect(screen.getByLabelText('Request')).toHaveValue('ab12cd34')
    expect(screen.getByRole('link', { name: 'Download log file' })).toHaveAttribute('href', '/api/admin/logs/file')
  })

  it('filters by level and text', async () => {
    const user = userEvent.setup()
    const logs = vi.spyOn(api, 'logs').mockResolvedValue(VIEW)
    page()
    await screen.findByRole('table', { name: 'Log' })
    await user.click(screen.getByRole('combobox', { name: 'At least' }))
    await user.click(within(screen.getByRole('listbox')).getByRole('option', { name: 'WARN' }))
    await user.type(screen.getByLabelText('Containing'), 'bob')
    await waitFor(() => expect(logs).toHaveBeenLastCalledWith(expect.objectContaining({ level: 'WARN', text: 'bob' })))
  })

  it('switches to detailed logging, or to tracing every call', async () => {
    const user = userEvent.setup()
    vi.spyOn(api, 'logs').mockResolvedValue(VIEW)
    const set = vi.spyOn(api, 'setLogLevel').mockResolvedValue({ level: 'DEBUG' })
    page()
    await screen.findByRole('table', { name: 'Log' })
    await user.click(screen.getByRole('combobox', { name: 'Logging detail' }))
    await user.click(screen.getByRole('option', { name: 'Detailed' }))
    expect(set).toHaveBeenCalledWith('DEBUG')
    await user.click(screen.getByRole('combobox', { name: 'Logging detail' }))
    await user.click(screen.getByRole('option', { name: 'Trace every call' }))
    expect(set).toHaveBeenCalledWith('TRACE')
  })

  it('says when there is no log file', async () => {
    vi.spyOn(api, 'logs').mockResolvedValue({ ...VIEW, available: false, entries: [] })
    page()
    expect(await screen.findByText(/There is no log file/)).toBeInTheDocument()
  })
})

describe('Error reference', () => {
  it('shows the request id of a failed call, so an administrator can find it', () => {
    const error = new ApiError(500, 'Something went wrong on the server.')
    error.requestId = 'ab12cd34'
    renderWithProviders(<ErrorSummary error={error} />)
    expect(screen.getByText('ab12cd34')).toBeInTheDocument()
    expect(screen.getByText(/Reference/)).toBeInTheDocument()
  })
})
