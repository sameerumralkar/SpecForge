import { beforeEach, describe, expect, it, vi } from 'vitest'
import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { Route, Routes } from 'react-router'
import { api } from '../api/client'
import type { DatabaseDesign, DbTable, Payload } from '../api/types'
import { DatabasePage } from '../pages/DatabasePage'
import { renderWithProviders } from './render'

const merchant: DbTable = {
  id: 't1', position: 0, name: 'merchant', description: null, object: 'Merchant', referencedBy: ['qr_code.merchant_id'], indexes: [],
  columns: [{ name: 'merchant_id', type: 'VARCHAR', length: 20, primaryKey: true, nullable: false, field: 'merchantId' },
    { name: 'name', type: 'VARCHAR', length: 100, nullable: false, field: 'name' }],
}
const qr: DbTable = {
  id: 't2', position: 1, name: 'qr_code', description: 'A QR code', object: 'QrCode', referencedBy: [], indexes: [],
  columns: [{ name: 'qr_id', type: 'UUID', primaryKey: true, nullable: false, field: 'qrId' },
    { name: 'merchant_id', type: 'VARCHAR', length: 20, nullable: false, references: 'merchant', referencesColumn: 'merchant_id', onDelete: 'CASCADE' }],
}
const DESIGN: DatabaseDesign = {
  dialect: 'ORACLE', problems: [{ severity: 'WARNING', where: 'merchant.name', message: 'something to check' }],
  dialects: [{ dialect: 'POSTGRESQL', label: 'PostgreSQL' }, { dialect: 'ORACLE', label: 'Oracle' }, { dialect: 'MYSQL', label: 'MySQL' }, { dialect: 'MARIADB', label: 'MariaDB' }],
  tables: [merchant, qr],
  views: [{ id: 'v1', position: 0, name: 'qr_with_merchant', from: 'qr_code', joins: [{ type: 'INNER', table: 'merchant', leftColumn: 'qr_code.merchant_id', rightColumn: 'merchant_id' }],
    columns: [{ expression: 'qr_code.qr_id' }, { expression: 'merchant.name', alias: 'merchant_name' }], select: 'SELECT qr_code.qr_id,\n       merchant.name AS merchant_name\n  FROM qr_code' }],
}
const PAYLOADS = [
  { id: 'p1', name: 'QrCode', role: 'OBJECT', fields: [{ name: 'qrId', type: 'UUID' }, { name: 'merchantId', type: 'STRING' }, { name: 'qrType', type: 'STRING' }] },
  { id: 'p2', name: 'Merchant', role: 'OBJECT', fields: [{ name: 'merchantId', type: 'STRING' }, { name: 'name', type: 'STRING' }] },
] as unknown as Payload[]

const page = (path: string) => renderWithProviders(
  <Routes><Route path="/projects/:projectId/database/:tab?/:itemId?" element={<DatabasePage />} /></Routes>, [
    [['projects', 'p', 'database'], DESIGN], [['projects', 'p', 'payloads'], PAYLOADS],
  ], path)

describe('Database design', () => {
  beforeEach(() => {
    vi.restoreAllMocks()
    vi.spyOn(api, 'database').mockResolvedValue(DESIGN)
  })

  it('edits a table: a new column linked to another table, and an index', async () => {
    const user = userEvent.setup()
    const update = vi.spyOn(api, 'updateTable').mockResolvedValue(qr)
    page('/projects/p/database/tables/t2')
    expect(screen.getByText(/something to check/)).toBeInTheDocument()
    expect(screen.getByRole('combobox', { name: 'Database' })).toHaveTextContent('Oracle')
    const columns = screen.getByRole('table', { name: 'Columns' })
    expect(within(columns).getByLabelText('Column 2 links to table')).toHaveTextContent('merchant')
    await user.click(screen.getByRole('button', { name: 'Add a column' }))
    await user.type(within(columns).getByLabelText('Column 3 name'), 'qr_type')
    await user.clear(within(columns).getByLabelText('Column 3 size'))
    await user.type(within(columns).getByLabelText('Column 3 size'), '12')
    await user.click(within(columns).getByLabelText('Column 3 is required'))
    await user.click(within(columns).getByRole('combobox', { name: 'Column 3 stores field' }))
    await user.click(screen.getByRole('option', { name: 'qrType' }))
    await user.click(screen.getByRole('button', { name: 'Add an index' }))
    await user.click(screen.getByLabelText('Indexed columns'))
    await user.click(screen.getByRole('option', { name: 'merchant_id' }))
    await user.click(screen.getByRole('button', { name: 'Save' }))
    await waitFor(() => expect(update).toHaveBeenCalled())
    const [, id, body] = update.mock.calls[0]
    expect(id).toBe('t2')
    expect(body.columns[1]).toMatchObject({ references: 'merchant', referencesColumn: 'merchant_id', onDelete: 'CASCADE' })
    expect(body.columns[2]).toMatchObject({ name: 'qr_type', type: 'VARCHAR', length: 12, nullable: false, field: 'qrType', references: null })
    expect(body.indexes).toEqual([{ name: null, columns: ['merchant_id'], unique: false }])
  })

  it('switches the database and shows the DDL for any of the four', async () => {
    const user = userEvent.setup()
    const setDialect = vi.spyOn(api, 'setDbDialect').mockResolvedValue({ ...DESIGN, dialect: 'MARIADB' })
    const ddl = vi.spyOn(api, 'ddl').mockImplementation(async (_p, d) => `-- schema for ${d}\nCREATE TABLE merchant (...);`)
    page('/projects/p/database/ddl')
    expect(await screen.findByText(/schema for ORACLE/)).toBeInTheDocument()
    await user.click(screen.getByRole('combobox', { name: 'DDL for' }))
    await user.click(screen.getByRole('option', { name: 'PostgreSQL' }))
    expect(await screen.findByText(/schema for POSTGRESQL/)).toBeInTheDocument()
    expect(ddl).toHaveBeenCalledWith('p', 'POSTGRESQL')
    expect(screen.getByRole('link', { name: 'Download .sql' })).toHaveAttribute('href', '/api/projects/p/database/ddl?dialect=POSTGRESQL&download=true')
    await user.click(screen.getByRole('combobox', { name: 'Database' }))
    await user.click(screen.getByRole('option', { name: 'MariaDB' }))
    expect(setDialect).toHaveBeenCalledWith('p', 'MARIADB')
  })

  it('builds a view from joins and columns, and shows the SELECT', async () => {
    const user = userEvent.setup()
    const update = vi.spyOn(api, 'updateView').mockResolvedValue(DESIGN.views[0])
    page('/projects/p/database/views/v1')
    expect(screen.getByLabelText('The SELECT it runs')).toHaveTextContent('merchant.name AS merchant_name')
    expect(screen.getByLabelText('Join 1 column of the view')).toHaveTextContent('qr_code.merchant_id')
    await user.type(screen.getByLabelText(/Only rows where/), "merchant.status = 'ACTIVE'")
    await user.click(screen.getByRole('button', { name: 'Save' }))
    await waitFor(() => expect(update).toHaveBeenCalledWith('p', 'v1', expect.objectContaining({
      from: 'qr_code', where: "merchant.status = 'ACTIVE'", sql: null,
      columns: [{ expression: 'qr_code.qr_id', alias: null }, { expression: 'merchant.name', alias: 'merchant_name' }],
    })))
  })

  it('creates tables from the objects the Persist rules save', async () => {
    const user = userEvent.setup()
    vi.spyOn(api, 'persistedObjects').mockResolvedValue(['QrCode'])
    const create = vi.spyOn(api, 'tablesFromObjects').mockResolvedValue({ created: ['qr_code', 'merchant'], skipped: [], database: DESIGN })
    page('/projects/p/database/tables')
    await user.click(screen.getByRole('button', { name: 'Create from objects…' }))
    const dialog = screen.getByRole('dialog')
    expect(await within(dialog).findByRole('checkbox', { name: 'QrCode' })).toBeChecked()
    await user.click(within(dialog).getByRole('checkbox', { name: 'Merchant' }))
    await user.click(within(dialog).getByRole('button', { name: 'Create the tables' }))
    expect(create).toHaveBeenCalledWith('p', ['QrCode', 'Merchant'])
    expect(await within(dialog).findByText('Made qr_code, merchant.')).toBeInTheDocument()
  })
})
