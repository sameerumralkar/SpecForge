import { Fragment, useEffect, useMemo, useRef, useState, type KeyboardEvent } from 'react'
import { Autocomplete, Box, Card, Chip, IconButton, Stack, TextField, Tooltip, Typography } from '@mui/material'
import AddBoxOutlinedIcon from '@mui/icons-material/AddBoxOutlined'
import IndeterminateCheckBoxOutlinedIcon from '@mui/icons-material/IndeterminateCheckBoxOutlined'
import UnfoldLessIcon from '@mui/icons-material/UnfoldLess'
import type { MapCapability } from '../../api/types'
import { nodeKey, type MapIndex, type MapNode, type TreeEntry } from '../../lib/capabilityMap'
import { KIND_ICONS, LEVEL_COLOURS, colourOf, tint } from './visuals'

const keyOf = (path: MapNode[]) => path.map(nodeKey).join('/')
const MAX_DEPTH = 40

/**
 * The left panel of the capability map: a search for a capability at any level, and a navigation tree from the
 * L1 capabilities down through every level to endpoints, their objects and processing rules, and the objects'
 * fields. It starts folded into the L1 capabilities; a + opens an item's children. Selecting an item shows its
 * radial on the right, and the tree opens to follow what is selected there.
 */
export function CapabilityTree({ index, path, onSelect }: { index: MapIndex; path: MapNode[]; onSelect: (path: MapNode[]) => void }) {
  const [expanded, setExpanded] = useState<Set<string>>(() => new Set())
  const selectedKey = keyOf(path)
  const box = useRef<HTMLDivElement>(null)

  // Keep the selection's ancestors open, so a click in the radial shows where it is in the tree.
  useEffect(() => {
    if (path.length < 2) return
    setExpanded((open) => {
      const next = new Set(open)
      for (let i = 1; i < path.length; i++) next.add(keyOf(path.slice(0, i)))
      return next.size === open.size ? open : next
    })
  }, [selectedKey]) // eslint-disable-line react-hooks/exhaustive-deps

  useEffect(() => {
    box.current?.querySelector<HTMLElement>('[aria-selected="true"]')?.scrollIntoView?.({ block: 'nearest' })
  }, [selectedKey, expanded])

  const toggle = (key: string, open?: boolean) => setExpanded((cur) => {
    const next = new Set(cur)
    if (open ?? !next.has(key)) next.add(key)
    else next.delete(key)
    return next
  })
  const select = (p: MapNode[]) => {
    onSelect(p)
    toggle(keyOf(p), true)
  }

  const roots = useMemo(() => index.treeRoots(), [index])
  const unmapped = useMemo(() => index.treeUnmapped(), [index])
  const options = useMemo(() => index.searchable(), [index])

  return (
    <Card variant="outlined" sx={{ position: 'sticky', top: 0, maxHeight: 'calc(100vh - 240px)', display: 'flex', flexDirection: 'column' }}>
      <Box sx={{ p: 1.5, borderBottom: 1, borderColor: 'divider' }}>
        <Autocomplete
          size="small"
          options={options}
          value={null}
          blurOnSelect
          clearOnBlur
          getOptionLabel={(o) => o.capability.name}
          isOptionEqualToValue={(a, b) => a.capability.id === b.capability.id}
          filterOptions={(list, { inputValue }) => {
            const q = inputValue.trim().toLowerCase()
            return q ? list.filter((o) => `${o.capability.name} ${o.capability.code ?? ''} ${o.path} l${o.capability.level}`.toLowerCase().includes(q)) : list
          }}
          onChange={(_, o) => o && select(index.trailTo(o.capability.id))}
          renderOption={({ key, ...props }, o) => (
            <li key={key} {...props}>
              <Stack direction="row" spacing={1} sx={{ alignItems: 'flex-start', width: '100%' }}>
                <LevelChip capability={o.capability} />
                <Box sx={{ minWidth: 0 }}>
                  <Typography variant="body2" sx={{ fontWeight: 500 }}>{o.capability.name}{o.capability.code ? ` · ${o.capability.code}` : ''}</Typography>
                  <Typography variant="caption" color="text.secondary" sx={{ display: 'block' }}>{o.path}</Typography>
                </Box>
              </Stack>
            </li>
          )}
          noOptionsText="No capability matches."
          renderInput={(params) => <TextField {...params} label="Find a capability" placeholder="Any level, L1 to L8: name, code or path" />}
        />
      </Box>
      <Stack direction="row" sx={{ alignItems: 'center', px: 1.5, py: 0.5, borderBottom: 1, borderColor: 'divider', bgcolor: 'grey.50' }}>
        <Typography variant="caption" sx={{ flex: 1, textTransform: 'uppercase', letterSpacing: 0.4, color: 'text.secondary' }}>
          L1 · {index.levelName(1)}
        </Typography>
        <Tooltip title="Fold everything into the L1 capabilities">
          <span>
            <IconButton size="small" aria-label="Collapse all" disabled={expanded.size === 0} onClick={() => setExpanded(new Set())}>
              <UnfoldLessIcon fontSize="small" />
            </IconButton>
          </span>
        </Tooltip>
      </Stack>
      <Box ref={box} sx={{ overflow: 'auto', py: 0.5 }}>
        <Box role="tree" aria-label="Capability tree">
          {roots.length === 0 && <Typography variant="body2" color="text.secondary" sx={{ px: 2, py: 1 }}>No capabilities yet: build the map on the Capabilities page.</Typography>}
          {roots.map((r) => (
            <TreeItem key={nodeKey(r.node)} entry={r} parent={[]} index={index} expanded={expanded} selectedKey={selectedKey} onToggle={toggle} onSelect={select} />
          ))}
        </Box>
        {unmapped.length > 0 && (
          <>
            <Typography variant="caption" sx={{ display: 'block', px: 1.5, pt: 1.5, pb: 0.5, textTransform: 'uppercase', letterSpacing: 0.4, color: 'text.secondary' }}>
              Endpoints not mapped
            </Typography>
            <Box role="tree" aria-label="Endpoints not mapped to a capability">
              {unmapped.map((r) => (
                <TreeItem key={nodeKey(r.node)} entry={r} parent={[]} index={index} expanded={expanded} selectedKey={selectedKey} onToggle={toggle} onSelect={select} />
              ))}
            </Box>
          </>
        )}
      </Box>
    </Card>
  )
}

function LevelChip({ capability }: { capability: MapCapability }) {
  const c = LEVEL_COLOURS[capability.level - 1] ?? LEVEL_COLOURS[0]
  return <Chip size="small" label={`L${capability.level}`} sx={{ height: 20, fontSize: 11, fontWeight: 700, color: '#fff', bgcolor: c, flexShrink: 0, mt: 0.25 }} />
}

function TreeItem({ entry, parent, index, expanded, selectedKey, onToggle, onSelect }: {
  entry: TreeEntry
  parent: MapNode[]
  index: MapIndex
  expanded: Set<string>
  selectedKey: string
  onToggle: (key: string, open?: boolean) => void
  onSelect: (path: MapNode[]) => void
}) {
  const path = [...parent, entry.node]
  const key = keyOf(path)
  const open = expanded.has(key) && entry.count > 0
  const selected = key === selectedKey
  const depth = parent.length
  const colour = colourOf(entry)
  const Icon = KIND_ICONS[entry.kind === 'field' && entry.count > 0 ? 'object' : entry.kind]
  const children = open && depth < MAX_DEPTH ? index.treeChildren(entry.node) : []

  const keys = (e: KeyboardEvent) => {
    if (e.target !== e.currentTarget) return
    if (e.key === 'Enter' || e.key === ' ') { e.preventDefault(); onSelect(path) }
    else if (e.key === 'ArrowRight' && entry.count > 0) { e.preventDefault(); onToggle(key, true) }
    else if (e.key === 'ArrowLeft') { e.preventDefault(); onToggle(key, false) }
  }

  return (
    <Fragment>
      <Stack direction="row" role="treeitem" tabIndex={0} aria-level={depth + 1} aria-selected={selected}
        aria-expanded={entry.count > 0 ? open : undefined} aria-label={`${entry.badge ? `${entry.badge} ` : ''}${entry.label}`}
        onClick={() => onSelect(path)} onKeyDown={keys}
        sx={{
          alignItems: 'center', pl: 0.5 + depth * 1.75, pr: 1, py: 0.25, cursor: 'pointer', minHeight: 32, position: 'relative',
          bgcolor: selected ? tint(colour, 0.86) : 'transparent', borderLeft: 3, borderColor: selected ? colour : 'transparent',
          '&:hover': { bgcolor: selected ? tint(colour, 0.82) : 'action.hover' },
          '&:focus-visible': { outline: `2px solid ${colour}`, outlineOffset: -2 },
        }}>
        {entry.count > 0 ? (
          <IconButton size="small" sx={{ p: 0.25, mr: 0.25, color: 'text.secondary' }} aria-label={`${open ? 'Collapse' : 'Expand'} ${entry.label}`} tabIndex={-1}
            onClick={(e) => { e.stopPropagation(); onToggle(key) }}>
            {open ? <IndeterminateCheckBoxOutlinedIcon sx={{ fontSize: 18 }} /> : <AddBoxOutlinedIcon sx={{ fontSize: 18 }} />}
          </IconButton>
        ) : <Box sx={{ width: 24, mr: 0.25, flexShrink: 0 }} />}
        <Icon sx={{ fontSize: 17, color: colour, mr: 0.75, flexShrink: 0 }} />
        <Typography variant="body2" noWrap sx={{ flex: 1, minWidth: 0, fontWeight: selected ? 600 : 400 }} title={[entry.label, entry.sub].filter(Boolean).join(' · ')}>
          {entry.label}
        </Typography>
        {entry.badge && (
          <Typography component="span" sx={{ ml: 0.75, px: 0.6, fontSize: 10.5, fontWeight: 700, lineHeight: '16px', borderRadius: 1, flexShrink: 0,
            color: colour, border: 1, borderColor: tint(colour, 0.6) }}>{entry.badge}</Typography>
        )}
        {entry.count > 0 && <Typography component="span" variant="caption" color="text.secondary" sx={{ ml: 0.75, flexShrink: 0 }}>{entry.count}</Typography>}
      </Stack>
      {open && (
        <Box role="group">
          {children.map((c) => (
            <TreeItem key={nodeKey(c.node) + c.key} entry={c} parent={path} index={index} expanded={expanded} selectedKey={selectedKey} onToggle={onToggle} onSelect={onSelect} />
          ))}
        </Box>
      )}
    </Fragment>
  )
}
