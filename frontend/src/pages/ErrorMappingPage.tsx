import { useState } from 'react'
import { Link as RouterLink, useParams } from 'react-router'
import { useQuery } from '@tanstack/react-query'
import {
  Alert, Box, Button, Card, Chip, CircularProgress, InputAdornment, Link, MenuItem, Stack, Table, TableBody, TableCell, TableHead, TableRow,
  TextField, Typography,
} from '@mui/material'
import DownloadIcon from '@mui/icons-material/Download'
import SearchIcon from '@mui/icons-material/Search'
import { api } from '../api/client'
import { CONSTRAINT_LABEL, type ErrorCodeMappingRow } from '../api/types'
import { ErrorSummary } from '../components/ErrorSummary'
import { toCsv } from '../lib/csv'
import { saveBlob } from '../lib/diagrams'
import { mono } from '../theme'

const SOURCE: Record<ErrorCodeMappingRow['source'], { label: string; hint: string }> = {
  FIELD_CONSTRAINT: { label: 'Field rule', hint: 'A basic rule of the field (required, a length, the pattern…), with its own code wherever the field is used' },
  FIELD: { label: 'Field', hint: 'A code linked to the field' },
  RULE: { label: 'Processing rule', hint: 'A code linked to one of the API’s processing rules' },
  CHECK: { label: 'Validate check', hint: 'A check of a Validate rule that picks this code' },
}

const where = (r: ErrorCodeMappingRow) => (r.source === 'FIELD_CONSTRAINT' && r.constraint
  ? `${r.object}.${r.field}: ${CONSTRAINT_LABEL[r.constraint].toLowerCase()}` : r.detail)

/**
 * The error code mapping: each API with every error code it can answer with, as the API answers with it (Application
 * code + Repository + Error code), and why: a field's rule, a field, a processing rule or a Validate check.
 */
export function ErrorMappingPage() {
  const { projectId } = useParams()
  const mapping = useQuery({ queryKey: ['projects', projectId, 'error-code-mapping'], queryFn: () => api.errorCodeMapping(projectId!) })
  const [endpoint, setEndpoint] = useState('')
  const [source, setSource] = useState<ErrorCodeMappingRow['source'] | ''>('')
  const [query, setQuery] = useState('')

  if (mapping.error && !mapping.data) return <Box sx={{ p: 3 }}><ErrorSummary error={mapping.error} /></Box>
  if (!mapping.data) return <CircularProgress sx={{ m: 4 }} />
  const rows = mapping.data.rows
  const apis = [...new Map(rows.map((r) => [r.endpointId, r])).values()]
  const q = query.trim().toLowerCase()
  const shown = rows.filter((r) => (!endpoint || r.endpointId === endpoint) && (!source || r.source === source)
    && (!q || [r.fullCode, r.code, r.message, r.field ?? '', r.object ?? '', r.rule ?? '', r.endpoint].some((x) => x.toLowerCase().includes(q))))

  const download = () => {
    const csv = toCsv(['API', 'Method', 'Path or channel', 'Application', 'Repository', 'Full code', 'Error code', 'Status', 'Category', 'Source',
      'Object', 'Field', 'Field rule', 'Processing rule', 'Where', 'Message'],
    shown.map((r) => [r.endpoint, r.method, r.path, r.application, r.repository, r.fullCode, r.code, r.status, r.category, SOURCE[r.source].label,
      r.object, r.field, r.constraint ? CONSTRAINT_LABEL[r.constraint] : null, r.rule, where(r), r.message]))
    saveBlob(new Blob(['﻿' + csv], { type: 'text/csv;charset=utf-8' }), 'error-code-mapping.csv')
  }

  return (
    <Box sx={{ p: 3, maxWidth: 1500 }}>
      <Stack direction="row" spacing={2} sx={{ alignItems: 'center', mb: 2 }}>
        <Box sx={{ flex: 1, minWidth: 0 }}>
          <Typography variant="h5">Error code mapping</Typography>
          <Typography variant="body2" color="text.secondary">
            Every error code each API can answer with, named Application code + Repository + Error code (the prefixes come from
            Administration → Applications and repositories), and why: a basic rule of a field (wherever the field is used), a code on
            a field, a processing rule or a Validate check.
          </Typography>
        </Box>
        <Button startIcon={<DownloadIcon />} onClick={download} disabled={!shown.length}>CSV</Button>
      </Stack>
      {mapping.data.problems.length > 0 && (
        <Alert severity="warning" sx={{ mb: 2 }}>
          <Typography variant="body2" sx={{ fontWeight: 600 }}>Some codes have no prefix, or only part of one:</Typography>
          <Box component="ul" sx={{ m: 0, pl: 2.5 }}>
            {mapping.data.problems.map((p) => <li key={p}><Typography variant="body2">{p}</Typography></li>)}
          </Box>
        </Alert>
      )}
      <Stack direction="row" spacing={1.5} sx={{ mb: 2, alignItems: 'center', flexWrap: 'wrap', rowGap: 1 }}>
        <TextField select size="small" label="API" value={endpoint} onChange={(e) => setEndpoint(e.target.value)} sx={{ width: 260 }}
          slotProps={{ select: { displayEmpty: true }, inputLabel: { shrink: true } }}>
          <MenuItem value="">All APIs ({apis.length})</MenuItem>
          {apis.map((a) => <MenuItem key={a.endpointId} value={a.endpointId}>{a.endpoint}</MenuItem>)}
        </TextField>
        <TextField size="small" placeholder="Find a code, field, rule or message" value={query} onChange={(e) => setQuery(e.target.value)} sx={{ width: 300 }}
          slotProps={{ input: { startAdornment: <InputAdornment position="start"><SearchIcon fontSize="small" /></InputAdornment> } }} />
        <Stack direction="row" spacing={1} aria-label="Filter by source">
          <Chip label="All sources" color={source ? 'default' : 'primary'} onClick={() => setSource('')} />
          {(Object.keys(SOURCE) as ErrorCodeMappingRow['source'][]).map((s) => (
            <Chip key={s} label={SOURCE[s].label} title={SOURCE[s].hint} variant={source === s ? 'filled' : 'outlined'} color={source === s ? 'primary' : 'default'}
              onClick={() => setSource(source === s ? '' : s)} />
          ))}
        </Stack>
        <Box sx={{ flex: 1 }} />
        <Typography variant="body2" color="text.secondary">{shown.length} of {rows.length}</Typography>
      </Stack>
      <Card variant="outlined">
        <Table size="small" aria-label="Error code mapping">
          <TableHead>
            <TableRow>
              <TableCell sx={{ width: 190 }}>Full code</TableCell>
              <TableCell>API</TableCell>
              <TableCell sx={{ width: 130 }}>Source</TableCell>
              <TableCell>Where</TableCell>
              <TableCell>Message</TableCell>
              <TableCell sx={{ width: 60 }}>Status</TableCell>
            </TableRow>
          </TableHead>
          <TableBody>
            {shown.length === 0 && (
              <TableRow><TableCell colSpan={6}>
                <Typography variant="body2" color="text.secondary">
                  {rows.length ? 'Nothing matches.' : 'No API answers with an error code yet: link codes to fields, their rules, or processing rules.'}
                </Typography>
              </TableCell></TableRow>
            )}
            {shown.map((r, i) => (
              <TableRow key={`${r.endpointId}-${r.codeId}-${r.source}-${i}`} hover>
                <TableCell>
                  <Typography sx={{ ...mono, fontSize: 13, fontWeight: 600 }}>{r.fullCode}</Typography>
                  {r.fullCode !== r.code && <Typography variant="caption" color="text.secondary" sx={mono}>base {r.code}</Typography>}
                </TableCell>
                <TableCell>
                  <Link component={RouterLink} to={`/projects/${projectId}/endpoints/${r.endpointId}`} sx={{ ...mono, fontSize: 13 }}>{r.endpoint}</Link>
                  <Typography variant="caption" color="text.secondary" sx={{ display: 'block', ...mono }}>{r.method} {r.path}</Typography>
                </TableCell>
                <TableCell><Chip size="small" variant="outlined" label={SOURCE[r.source].label} title={SOURCE[r.source].hint} /></TableCell>
                <TableCell sx={{ ...mono, fontSize: 12 }}>{where(r)}</TableCell>
                <TableCell>{r.message}</TableCell>
                <TableCell>{r.status}</TableCell>
              </TableRow>
            ))}
          </TableBody>
        </Table>
      </Card>
    </Box>
  )
}
