import AccountTreeIcon from '@mui/icons-material/AccountTreeOutlined'
import ApiIcon from '@mui/icons-material/ApiOutlined'
import DataObjectIcon from '@mui/icons-material/DataObjectOutlined'
import ArticleIcon from '@mui/icons-material/ArticleOutlined'
import RuleIcon from '@mui/icons-material/RuleOutlined'
import TextFieldsIcon from '@mui/icons-material/TextFieldsOutlined'
import type { RadialKind, RadialNode } from '../../lib/capabilityMap'

// Capabilities go from deep indigo (L1) to blue and cyan (L8); each other kind has its own colour.
export const LEVEL_COLOURS = ['#3730a3', '#4338ca', '#4f46e5', '#2563eb', '#1d4ed8', '#0369a1', '#0284c7', '#0e7490']
export const KIND_COLOURS: Record<Exclude<RadialKind, 'capability'>, string> = {
  endpoint: '#059669', object: '#9333ea', structure: '#475569', rule: '#ea580c', field: '#db2777',
}
export const KIND_ICONS: Record<RadialKind, typeof AccountTreeIcon> = {
  capability: AccountTreeIcon, endpoint: ApiIcon, object: DataObjectIcon, structure: ArticleIcon, rule: RuleIcon, field: TextFieldsIcon,
}
export const LEGEND: { label: string; colour: string; kind: RadialKind }[] = [
  { label: 'Capability (L1 → L8)', colour: LEVEL_COLOURS[2], kind: 'capability' },
  { label: 'Endpoint', colour: KIND_COLOURS.endpoint, kind: 'endpoint' },
  { label: 'Object', colour: KIND_COLOURS.object, kind: 'object' },
  { label: 'Structure', colour: KIND_COLOURS.structure, kind: 'structure' },
  { label: 'Processing rule', colour: KIND_COLOURS.rule, kind: 'rule' },
  { label: 'Field', colour: KIND_COLOURS.field, kind: 'field' },
]

export function colourOf(n: Pick<RadialNode, 'kind' | 'badge'>): string {
  if (n.kind === 'capability') return LEVEL_COLOURS[(Number(n.badge?.slice(1)) || 1) - 1] ?? LEVEL_COLOURS[0]
  return KIND_COLOURS[n.kind]
}

/** A colour mixed with white: {@code amount} 0 keeps it, 1 is white. */
export function tint(hex: string, amount: number): string {
  const n = parseInt(hex.slice(1), 16)
  const mix = (c: number) => Math.round(c + (255 - c) * amount)
  return `#${[(n >> 16) & 255, (n >> 8) & 255, n & 255].map((c) => mix(c).toString(16).padStart(2, '0')).join('')}`
}

