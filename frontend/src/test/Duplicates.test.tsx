import { beforeEach, describe, expect, it, vi } from 'vitest'
import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { Route, Routes } from 'react-router'
import { ErrorCodesPage } from '../pages/ErrorCodesPage'
import { ApiError, api } from '../api/client'
import type { ErrorCode } from '../api/types'
import { renderWithProviders } from './render'

const funds: ErrorCode = { id: 'c1', projectId: 'p', code: 'PAY-001', message: 'Insufficient funds', httpStatus: null, status: 422, category: 'BUSINESS', links: [] }
const lookAlike = () => new ApiError(409, 'Error code PAY-002 looks like a duplicate: says the same as PAY-001', [], [], [
  { field: 'message', message: "says the same as PAY-001 ('Insufficient funds')", existingId: 'c1', existingName: 'PAY-001' },
])

const page = () => renderWithProviders(<Routes><Route path="/projects/:projectId/errors" element={<ErrorCodesPage />} /></Routes>, [
  [['projects', 'p', 'error-codes'], [funds]], [['projects', 'p', 'payloads'], []], [['projects', 'p', 'endpoints'], []],
], '/projects/p/errors')

async function fillNewCode(user: ReturnType<typeof userEvent.setup>) {
  await user.click(screen.getByRole('button', { name: 'New error code' }))
  await user.type(screen.getByLabelText(/^Code/), 'PAY-002')
  await user.click(screen.getByRole('combobox', { name: /Category/ }))
  await user.click(screen.getByRole('option', { name: 'BUSINESS (422)' }))
  await user.type(screen.getByLabelText(/^Message/), 'insufficient funds')
  await user.click(screen.getByRole('button', { name: 'Create' }))
}

describe('Duplicate checks', () => {
  beforeEach(() => vi.restoreAllMocks())

  it('warns about a look-alike and saves anyway when asked', async () => {
    const user = userEvent.setup()
    const created = { ...funds, id: 'c2', code: 'PAY-002', message: 'insufficient funds' }
    const create = vi.spyOn(api, 'createErrorCode').mockRejectedValueOnce(lookAlike()).mockResolvedValueOnce(created)
    vi.spyOn(api, 'setErrorCodeLinks').mockResolvedValue(created)
    page()
    await fillNewCode(user)

    const warning = await screen.findByRole('dialog', { name: 'Possible duplicate' })
    expect(within(warning).getByRole('list', { name: 'Look-alikes' })).toHaveTextContent("says the same as PAY-001 ('Insufficient funds')")
    expect(warning).toHaveTextContent('Error code PAY-002 looks like something that is already there')
    await user.click(within(warning).getByRole('button', { name: 'Save anyway' }))
    await waitFor(() => expect(create).toHaveBeenLastCalledWith('p', expect.objectContaining({ code: 'PAY-002' }), true))
    expect(create).toHaveBeenCalledTimes(2)
    expect(create.mock.calls[0][2]).toBe(false)
  })

  it('goes back to the form, with nothing saved and no error, when you choose to change it', async () => {
    const user = userEvent.setup()
    const create = vi.spyOn(api, 'createErrorCode').mockRejectedValue(lookAlike())
    page()
    await fillNewCode(user)
    const warning = await screen.findByRole('dialog', { name: 'Possible duplicate' })
    await user.click(within(warning).getByRole('button', { name: 'Go back and change it' }))
    await waitFor(() => expect(screen.queryByRole('dialog', { name: 'Possible duplicate' })).not.toBeInTheDocument())
    expect(create).toHaveBeenCalledTimes(1)
    expect(screen.getByLabelText(/^Message/)).toHaveValue('insufficient funds')
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
  })
})
