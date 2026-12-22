import { useState } from 'react'
import { describe, expect, it } from 'vitest'
import { screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { TranslationsEditor } from '../components/languages/TranslationsEditor'
import { LANGUAGES, translatedCount, type Translations } from '../lib/languages'
import { renderWithProviders } from './render'

describe('Languages', () => {
  it('offers English plus Thai, Bahasa Indonesia, Malay, Chinese (Simplified) and Vietnamese', () => {
    expect(LANGUAGES.map((l) => l.tag)).toEqual(['th', 'id', 'ms', 'zh-CN', 'vi'])
    expect(translatedCount({ th: { message: 'x' }, vi: { message: ' ' } }, ['message'])).toBe(1)
  })

  it('edits the same text in each language, and counts the languages done', async () => {
    const user = userEvent.setup()
    let latest: Translations = {}
    function Harness() {
      const [value, setValue] = useState<Translations>({ th: { message: 'จำนวนเงินต้องเป็นบวก' } })
      return <TranslationsEditor title="In other languages" value={value} onChange={(v) => { setValue(v); latest = v }}
        properties={[{ key: 'message', label: 'Message', english: 'The amount must be positive' }]} />
    }
    renderWithProviders(<Harness />)
    const section = screen.getByRole('region', { name: 'In other languages' })
    expect(within(section).getByText('1 of 5 languages')).toBeInTheDocument()
    await user.click(within(section).getByRole('button', { name: 'In other languages' }))
    expect(within(section).getByText('English: The amount must be positive')).toBeInTheDocument()
    const vi = within(section).getByLabelText('Message in Vietnamese')
    expect(vi).toHaveAttribute('lang', 'vi')
    await user.type(vi, 'Số tiền phải dương')
    expect(latest.vi?.message).toBe('Số tiền phải dương')
    expect(within(section).getByText('2 of 5 languages')).toBeInTheDocument()
    await user.clear(within(section).getByLabelText('Message in Thai'))
    expect(latest.th).toBeUndefined()
  })
})
