import { beforeEach, describe, expect, it, vi } from 'vitest'
import { screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { Route, Routes } from 'react-router'
import { ProjectPage } from '../pages/ProjectPage'
import { ApiError, api } from '../api/client'
import { fieldHelp } from '../lib/help'
import { fieldUnder } from '../components/help/FieldHelpLayer'
import type { Project } from '../api/types'
import { renderWithProviders } from './render'

const project: Project = {
  id: 'p', name: 'Shop', basePackage: 'com.acme.shop', version: '1.0.0', description: '', defaultImplementationStyle: 'IMPLEMENTATION_CLASS',
  allowCircularReferences: false, dtoSuffix: null, dtoPackage: 'dto', dtoStyle: 'CLASS', payloadCount: 3, endpointCount: 2,
  createdAt: '2026-12-01T00:00:00Z', updatedAt: '2026-12-01T00:00:00Z',
}
const page = () => renderWithProviders(<Routes><Route path="/projects/:projectId" element={<ProjectPage />} /></Routes>,
  [[['projects', 'p'], project]], '/projects/p')

describe('Generated value classes', () => {
  beforeEach(() => vi.restoreAllMocks())

  it('shows an example, and saves a VO suffix, a vo package and records', async () => {
    const user = userEvent.setup()
    const update = vi.spyOn(api, 'updateProject').mockImplementation(async (_id, body) => ({ ...project, ...body }) as Project)
    page()
    const example = screen.getByLabelText('Example value class')
    expect(example).toHaveTextContent('package com.acme.shop.dto;')
    expect(example).toHaveTextContent('public class Order {')

    await user.type(screen.getByLabelText('Class name suffix'), 'VO')
    const pkg = screen.getByLabelText('Package')
    await user.clear(pkg)
    await user.type(pkg, 'vo')
    await user.click(screen.getByRole('combobox', { name: 'Written as' }))
    await user.click(screen.getByRole('option', { name: 'Java records' }))
    expect(example).toHaveTextContent('package com.acme.shop.vo;')
    expect(example).toHaveTextContent('public record OrderVO(UUID id, MoneyVO total')
    expect(example).toHaveTextContent('withTotal(MoneyVO total)')

    await user.click(screen.getByRole('button', { name: 'Save' }))
    await waitFor(() => expect(update).toHaveBeenCalledWith('p', expect.objectContaining({ dtoSuffix: 'VO', dtoPackage: 'vo', dtoStyle: 'RECORD' })))
  })

  it('shows what is wrong with a setting next to it', async () => {
    const user = userEvent.setup()
    vi.spyOn(api, 'updateProject').mockRejectedValue(new ApiError(400, 'The request has invalid values.', [
      { field: 'dtoSuffix', message: 'use letters and digits, starting with a letter, at most 30 (e.g. VO or Dto)' }]))
    page()
    await user.type(screen.getByLabelText('Class name suffix'), '1VO')
    await user.click(screen.getByRole('button', { name: 'Save' }))
    expect(await screen.findAllByText(/use letters and digits, starting with a letter/)).not.toHaveLength(0)
  })

  it('explains each setting', () => {
    page()
    for (const label of ['Class name suffix', 'Package']) {
      expect(fieldHelp(fieldUnder(screen.getByLabelText(label))?.label)).toBeTruthy()
    }
    expect(fieldHelp(fieldUnder(screen.getByRole('combobox', { name: 'Written as' }))?.label)).toMatch(/records/)
  })
})
