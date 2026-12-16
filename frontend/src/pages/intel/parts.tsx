import { Link as RouterLink } from 'react-router'
import { Box, Breadcrumbs, Chip, Link, Tooltip, Typography } from '@mui/material'
import type { Lineage, ScanStatus, TechnologyCount } from '../../api/intel'

export const mono = { fontFamily: 'ui-monospace, SFMono-Regular, Menlo, monospace', fontSize: 12.5 }

const STATUS_COLOR: Record<ScanStatus, 'default' | 'info' | 'success' | 'warning' | 'error'> = {
  NEVER: 'default', QUEUED: 'info', RUNNING: 'info', SUCCEEDED: 'success', PARTIAL: 'warning', FAILED: 'error', CANCELLED: 'default',
}
const STATUS_LABEL: Record<ScanStatus, string> = {
  NEVER: 'Not scanned', QUEUED: 'Queued', RUNNING: 'Scanning', SUCCEEDED: 'Scanned', PARTIAL: 'Scanned with errors', FAILED: 'Failed',
  CANCELLED: 'Cancelled',
}

export function StatusChip({ status }: { status: ScanStatus }) {
  return <Chip size="small" label={STATUS_LABEL[status]} color={STATUS_COLOR[status]} variant={status === 'NEVER' ? 'outlined' : 'filled'} />
}

/** Technologies found, read ones filled and detected-only ones outlined, so nothing passes for read that wasn't. */
export function TechnologyChips({ technologies }: { technologies: Record<string, TechnologyCount> }) {
  const entries = Object.entries(technologies ?? {}).sort((a, b) => Number(b[1].extracted) - Number(a[1].extracted) || b[1].files - a[1].files)
  if (!entries.length) return <Typography variant="body2" color="text.secondary">—</Typography>
  return (
    <Box sx={{ display: 'flex', gap: 0.5, flexWrap: 'wrap' }}>
      {entries.map(([key, t]) => (
        <Tooltip key={key} title={`${t.files} file${t.files === 1 ? '' : 's'}; ${t.extracted ? 'objects and fields extracted' : 'detected only: no extractor yet'}`}>
          <Chip size="small" label={t.label} color={t.extracted ? 'primary' : 'default'} variant={t.extracted ? 'filled' : 'outlined'} />
        </Tooltip>
      ))}
    </Box>
  )
}

export function shortCommit(id: string | null | undefined) {
  return id ? id.substring(0, 10) : null
}

export function when(iso: string | null | undefined) {
  return iso ? new Date(iso).toLocaleString() : '—'
}

/** Repository → commit → file → object (→ field): where a definition comes from, each step a link where there is a page. */
export function LineageTrail({ lineage }: { lineage: Lineage }) {
  return (
    <Breadcrumbs aria-label="Lineage" sx={{ fontSize: 14 }}>
      <Link component={RouterLink} to={`/intel/repositories/${lineage.repositoryId}`}>{lineage.repositoryName}</Link>
      {lineage.commitId && <Typography sx={{ ...mono }}>{lineage.branch ? `${lineage.branch} @ ` : ''}{shortCommit(lineage.commitId)}</Typography>}
      <Typography sx={{ ...mono }}>{lineage.path}{lineage.line ? `:${lineage.line}` : ''}</Typography>
      {lineage.fieldId
        ? <Link component={RouterLink} to={`/intel/objects/${lineage.objectId}`}>{lineage.objectName}</Link>
        : <Typography color="text.primary">{lineage.objectName}</Typography>}
      {lineage.fieldName && <Typography color="text.primary">{lineage.fieldName}</Typography>}
    </Breadcrumbs>
  )
}

/** "Inferred" and "declared" sources say a value isn't a plain fact of the source. */
export function DomainChip({ domain, source }: { domain: string | null; source: string | null }) {
  if (!domain) return <Typography variant="body2" color="text.secondary">—</Typography>
  const tip = source === 'INFERRED' ? 'Inferred (from the package or path), not stated in the source'
    : source === 'DECLARED' ? 'Declared in the source (x-business-domain)' : 'Set on the repository'
  return (
    <Tooltip title={tip}>
      <Chip size="small" label={domain + (source === 'INFERRED' ? ' (inferred)' : '')} variant={source === 'INFERRED' ? 'outlined' : 'filled'} />
    </Tooltip>
  )
}
