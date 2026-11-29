import { useEffect, useMemo, useState, type KeyboardEvent } from 'react'
import { Link as RouterLink } from 'react-router'
import { Box, Breadcrumbs, Button, Card, Chip, Link, Stack, Tooltip, Typography } from '@mui/material'
import ArrowBackIcon from '@mui/icons-material/ArrowBack'
import FirstPageIcon from '@mui/icons-material/FirstPage'
import OpenInNewIcon from '@mui/icons-material/OpenInNew'
import type { CapabilityMap } from '../../api/types'
import { MapIndex, nodeKey, type MapNode, type Radial, type RadialKind, type RadialNode } from '../../lib/capabilityMap'
import { KIND_COLOURS, KIND_ICONS, LEGEND, colourOf, tint } from './visuals'
import { CapabilityTree } from './CapabilityTree'

const gradientId = (hex: string) => `radial-grad-${hex.slice(1)}`

/** An icon from the MUI set, placed inside the SVG. */
function Glyph({ kind, size, colour }: { kind: RadialKind; size: number; colour: string }) {
  const Icon = KIND_ICONS[kind]
  return <Icon x={-size / 2} y={-size / 2} width={size} height={size} style={{ fontSize: size, color: colour }} />
}

const cut = (s: string | undefined, n: number) => (!s ? '' : s.length > n ? `${s.slice(0, n - 1)}…` : s)

/** Splits a name into at most {@code lines} lines of about {@code width} characters, for the centre circle. */
export function wrap(text: string, width: number, lines: number): string[] {
  const out: string[] = []
  let line = ''
  for (const word of text.split(/\s+|(?<=[a-z])(?=[A-Z])/)) {
    if (!word) continue
    const joiner = line && /\s/.test(text.charAt(text.indexOf(word) - 1)) ? ' ' : ''
    if ((line + joiner + word).length > width && line) {
      out.push(line)
      line = word
    } else line += joiner + word
  }
  if (line) out.push(line)
  if (out.length > lines) return [...out.slice(0, lines - 1), cut(out.slice(lines - 1).join(' '), width)]
  return out.map((l) => cut(l, width + 4))
}

/**
 * Where the items around the centre go. Up to 24 sit on one ring, which grows with their number; more are
 * shared out over rings of growing radius, each holding as many as its length allows.
 */
export function layout(count: number): { x: number; y: number; ring: number }[] {
  const out: { x: number; y: number; ring: number }[] = []
  const place = (here: number, radius: number, ring: number) => {
    const offset = ring % 2 ? Math.PI / here : 0
    for (let i = 0; i < here; i++) {
      const a = -Math.PI / 2 + offset + (2 * Math.PI * i) / here
      out.push({ x: Math.cos(a) * radius, y: Math.sin(a) * radius, ring })
    }
  }
  if (count <= 24) {
    if (count) place(count, Math.max(215, (count * 130) / (2 * Math.PI)), 0)
    return out
  }
  const radii: number[] = []
  for (let capacity = 0; capacity < count; ) {
    const r = 260 + radii.length * 140
    radii.push(r)
    capacity += Math.floor((2 * Math.PI * r) / 125)
  }
  const total = radii.reduce((a, b) => a + b, 0)
  let left = count
  radii.forEach((r, ring) => {
    const here = ring === radii.length - 1 ? left : Math.min(left, Math.round((count * r) / total))
    if (here > 0) place(here, r, ring)
    left -= here
  })
  return out
}

const activate = (go: () => void) => (e: KeyboardEvent) => {
  if (e.key === 'Enter' || e.key === ' ') {
    e.preventDefault()
    go()
  }
}

/**
 * The capability map as a radial view. Pick an L1 capability on the left; the right panel puts it at the centre
 * with what is linked to it around it. Clicking an item makes it the centre: the next level of capabilities down
 * to L8, then a capability's endpoints, an endpoint's objects and processing rules, and an object's fields.
 * Back steps out one level; Back to L1 returns to the L1 capability.
 */
export function CapabilityRadial({ map }: { map: CapabilityMap }) {
  const index = useMemo(() => new MapIndex(map), [map])
  const [path, setPath] = useState<MapNode[]>([])

  useEffect(() => { setPath([]) }, [map.projectId])

  // The trail of centres, ending where a node has gone from the map.
  const trail: { node: MapNode; radial: Radial }[] = []
  for (const node of path) {
    const radial = index.radial(node)
    if (!radial) break
    trail.push({ node, radial })
  }
  const current = trail[trail.length - 1]

  const open = (node: MapNode) => setPath((p) => [...p.slice(0, trail.length), node])
  const back = () => setPath(trail.slice(0, -1).map((t) => t.node))
  const toStart = () => setPath(trail.slice(0, 1).map((t) => t.node))
  const startsAtCapability = trail[0]?.node.kind === 'capability'

  return (
    <Box sx={{ display: 'grid', gridTemplateColumns: '290px minmax(0, 1fr)', gap: 2, alignItems: 'start' }}>
      <CapabilityTree index={index} path={trail.map((t) => t.node)} onSelect={setPath} />

      <Card variant="outlined" sx={{ p: 2, minHeight: 520 }} role="region" aria-label="Radial view">
        {!current ? (
          <Stack sx={{ alignItems: 'center', justifyContent: 'center', minHeight: 480, color: 'text.secondary', textAlign: 'center' }} spacing={1}>
            <Typography variant="h6">Choose a capability</Typography>
            <Typography variant="body2" sx={{ maxWidth: 440 }}>
              Pick an L1 capability in the tree, or find a capability at any level with the search. It opens here at the centre of a radial,
              with what is linked to it around it. Click one to make it the centre, and keep going to L8, then to its endpoints, their objects
              and processing rules, and the objects' fields.
            </Typography>
          </Stack>
        ) : (
          <>
            <Stack direction="row" spacing={1} sx={{ alignItems: 'center', mb: 1, flexWrap: 'wrap', rowGap: 1 }}>
              <Button size="small" variant="outlined" startIcon={<ArrowBackIcon />} onClick={back} disabled={trail.length < 2}>Back</Button>
              <Button size="small" variant="outlined" startIcon={<FirstPageIcon />} onClick={toStart} disabled={trail.length < 2}>
                {startsAtCapability ? 'Back to L1' : 'Back to the start'}
              </Button>
              <Box sx={{ flex: 1 }} />
              {current.radial.centre.editor && (
                <Button size="small" component={RouterLink} to={current.radial.centre.editor} endIcon={<OpenInNewIcon sx={{ fontSize: 16 }} />}>
                  Open in the editor
                </Button>
              )}
            </Stack>
            <Breadcrumbs aria-label="Where you are" maxItems={14} sx={{ mb: 1 }}>
              {trail.map((t, i) => (
                i === trail.length - 1
                  ? <Typography key={nodeKey(t.node)} variant="body2" color="text.primary">{crumb(t.radial)}</Typography>
                  : <Link key={nodeKey(t.node)} component="button" type="button" underline="hover" onClick={() => setPath(trail.slice(0, i + 1).map((x) => x.node))}>{crumb(t.radial)}</Link>
              ))}
            </Breadcrumbs>
            <RadialChart radial={current.radial} onOpen={open} />
            <Legend />
            <AroundList radial={current.radial} onOpen={open} />
          </>
        )}
      </Card>
    </Box>
  )
}

const crumb = (r: Radial) => (r.centre.kind === 'capability' ? `${r.centre.badge} ${r.centre.label}` : r.centre.label)

/** Where a satellite's label goes: on its outer side, away from the centre, so no line crosses it. */
export function labelPlace(x: number, y: number): { dx: number; dy: number; anchor: 'start' | 'middle' | 'end' } {
  const d = Math.hypot(x, y) || 1
  const cos = x / d
  const sin = y / d
  if (Math.abs(cos) >= 0.3) return { dx: cos > 0 ? 50 : -50, dy: 0, anchor: cos > 0 ? 'start' : 'end' }
  return sin < 0 ? { dx: 0, dy: -62, anchor: 'middle' } : { dx: 0, dy: 66, anchor: 'middle' }
}

const CENTRE_R = 88
const NODE_R = 31

function RadialChart({ radial, onOpen }: { radial: Radial; onOpen: (n: MapNode) => void }) {
  const spots = layout(radial.around.length)
  const halfW = Math.max(340, ...spots.map((s) => Math.abs(s.x) + (Math.abs(s.x) / (Math.hypot(s.x, s.y) || 1) >= 0.3 ? 300 : 140)))
  const halfH = Math.max(radial.around.length ? 0 : 210, ...spots.map((s) => Math.abs(s.y) + 105), 150)
  const rings = [...new Set(spots.map((s) => Math.round(Math.hypot(s.x, s.y))))]
  const { centre } = radial
  const lines = wrap(centre.label, 15, 3)
  const colour = colourOf(centre)
  const colours = [...new Set([colour, ...radial.around.map(colourOf)])]
  const [hover, setHover] = useState<string | null>(null)
  return (
    <Box sx={{
      display: 'flex', justifyContent: 'center', borderRadius: 3, py: 1,
      background: `radial-gradient(circle at 50% 50%, ${tint(colour, 0.9)} 0%, ${tint(colour, 0.96)} 35%, #ffffff 75%)`,
      '@keyframes radialIn': { from: { opacity: 0, transform: 'scale(0.94)' }, to: { opacity: 1, transform: 'scale(1)' } },
      '@keyframes nodeIn': { from: { opacity: 0, transform: 'scale(0.4)' }, to: { opacity: 1, transform: 'scale(1)' } },
      '@keyframes pulse': { '0%': { opacity: 0.55, transform: 'scale(1)' }, '70%': { opacity: 0, transform: 'scale(1.18)' }, '100%': { opacity: 0, transform: 'scale(1.18)' } },
      '& .radial-pop': { transformBox: 'fill-box', transformOrigin: 'center', animation: 'nodeIn 380ms cubic-bezier(.2,.9,.3,1.25) both' },
      '& .radial-pulse': { transformBox: 'fill-box', transformOrigin: 'center', animation: 'pulse 2.6s ease-out infinite' },
      '& .radial-node .radial-body': { transformBox: 'fill-box', transformOrigin: 'center', transition: 'transform 160ms ease' },
      '& .radial-node[role="button"]:hover .radial-body, & .radial-node[role="button"]:focus-visible .radial-body': { transform: 'scale(1.12)' },
      '& .radial-node[role="button"]:focus-visible .radial-focus': { opacity: 1 },
    }}>
      <svg key={centre.key} viewBox={`${-halfW} ${-halfH} ${halfW * 2} ${halfH * 2}`} width="100%"
        style={{ maxWidth: Math.min(halfW * 2, 1040), maxHeight: '74vh', animation: 'radialIn 260ms ease-out' }}
        role="group" aria-label={`${centre.badge ?? ''} ${centre.label} and what is linked to it`.trim()}>
        <defs>
          {colours.map((c) => (
            <linearGradient key={c} id={gradientId(c)} x1="0" y1="0" x2="1" y2="1">
              <stop offset="0%" stopColor={tint(c, 0.28)} />
              <stop offset="100%" stopColor={c} />
            </linearGradient>
          ))}
          <filter id="radial-shadow" x="-50%" y="-50%" width="200%" height="200%">
            <feDropShadow dx="0" dy="3" stdDeviation="4" floodColor="#0f172a" floodOpacity="0.18" />
          </filter>
          <filter id="radial-shadow-soft" x="-50%" y="-50%" width="200%" height="200%">
            <feDropShadow dx="0" dy="1" stdDeviation="2" floodColor="#0f172a" floodOpacity="0.10" />
          </filter>
        </defs>

        {/* Guide rings */}
        {rings.map((r) => <circle key={r} r={r} fill="none" stroke={colour} strokeOpacity={0.12} strokeWidth={1.5} strokeDasharray="3 7" />)}

        {/* Connectors: gentle curves from the centre's edge to each item's edge */}
        {radial.around.map((n, i) => {
          const { x, y } = spots[i]
          const d = Math.hypot(x, y) || 1
          const ux = x / d
          const uy = y / d
          const x1 = ux * (CENTRE_R + 8)
          const y1 = uy * (CENTRE_R + 8)
          const x2 = x - ux * (NODE_R + 6)
          const y2 = y - uy * (NODE_R + 6)
          const bend = 0.12 * d
          const cx = (x1 + x2) / 2 - uy * bend
          const cy = (y1 + y2) / 2 + ux * bend
          const on = hover === n.key
          return <path key={`l-${n.key}`} d={`M ${x1} ${y1} Q ${cx} ${cy} ${x2} ${y2}`} fill="none" stroke={colourOf(n)}
            strokeOpacity={on ? 0.9 : 0.35} strokeWidth={on ? 3 : 1.75} strokeLinecap="round" style={{ transition: 'all 160ms' }} />
        })}

        {/* The centre */}
        <g aria-label={`Centre: ${centre.badge ?? ''} ${centre.label}`.trim()}>
          <title>{[centre.label, centre.sub, centre.detail].filter(Boolean).join('\n')}</title>
          <circle className="radial-pulse" r={CENTRE_R + 6} fill="none" stroke={colour} strokeWidth={3} />
          <circle r={CENTRE_R + 12} fill={colour} opacity={0.08} />
          <circle r={CENTRE_R} fill={`url(#${gradientId(colour)})`} filter="url(#radial-shadow)" />
          <circle r={CENTRE_R - 6} fill="none" stroke="#fff" strokeOpacity={0.35} strokeWidth={1.5} />
          <g transform={`translate(0 ${-CENTRE_R + 32})`}><Glyph kind={centre.kind} size={20} colour="rgba(255,255,255,0.85)" /></g>
          {centre.badge && (
            <g transform={`translate(0 ${CENTRE_R - 4})`}>
              <rect x={-(cut(centre.badge, 10).length * 4.4 + 14)} y={-12} width={cut(centre.badge, 10).length * 8.8 + 28} height={24} rx={12} fill="#fff" filter="url(#radial-shadow-soft)" />
              <text y={5} textAnchor="middle" fill={colour} fontSize={13} fontWeight={700}>{cut(centre.badge, 10)}</text>
            </g>
          )}
          {lines.map((l, i) => (
            <text key={i} y={8 + i * 21 - (lines.length - 1) * 10} textAnchor="middle" fill="#fff" fontSize={18} fontWeight={650}>{l}</text>
          ))}
          {centre.sub && <text y={CENTRE_R - 28} textAnchor="middle" fill="#fff" fontSize={12} opacity={0.85}>{cut(centre.sub, 24)}</text>}
        </g>

        {radial.around.map((n, i) => (
          <Satellite key={n.key} n={n} x={spots[i].x} y={spots[i].y} delay={Math.min(i, 30) * 28} onOpen={onOpen}
            onHover={(on) => setHover(on ? n.key : null)} />
        ))}
        {radial.around.length === 0 && (
          <text y={CENTRE_R + 70} textAnchor="middle" fill="#64748b" fontSize={16}>{radial.empty}</text>
        )}
      </svg>
    </Box>
  )
}

function Satellite({ n, x, y, delay, onOpen, onHover }: {
  n: RadialNode; x: number; y: number; delay: number; onOpen: (node: MapNode) => void; onHover: (on: boolean) => void
}) {
  const colour = colourOf(n)
  const clickable = !!n.node
  const go = () => n.node && onOpen(n.node)
  const place = labelPlace(x, y)
  const label = cut(n.label, 24)
  const sub = cut(n.sub, 30)
  // A card behind the label, sized from the text (about 7.8px a character at 14px, 6.4px at 12px).
  const w = Math.max(label.length * 7.9, sub.length * 6.5) + 20
  const h = sub ? 42 : 26
  const rx = place.anchor === 'start' ? place.dx - 10 : place.anchor === 'end' ? place.dx - w + 10 : place.dx - w / 2
  const ry = place.anchor === 'middle' ? (place.dy < 0 ? place.dy - h + 12 : place.dy - 16) : place.dy - h / 2
  const ty = ry + (sub ? 18 : 18)
  const tx = place.anchor === 'start' ? rx + 10 : place.anchor === 'end' ? rx + w - 10 : place.dx
  return (
    <g transform={`translate(${x} ${y})`}>
      <g className="radial-node radial-pop" role={clickable ? 'button' : undefined} tabIndex={clickable ? 0 : undefined}
        aria-label={`${n.badge ? `${n.badge} ` : ''}${n.label}`} onClick={go} onKeyDown={clickable ? activate(go) : undefined}
        onMouseEnter={() => onHover(true)} onMouseLeave={() => onHover(false)} onFocus={() => onHover(true)} onBlur={() => onHover(false)}
        style={{ cursor: clickable ? 'pointer' : 'default', outline: 'none', animationDelay: `${delay}ms` }}>
        <title>{[n.label, n.sub, clickable ? 'Click to open' : null].filter(Boolean).join('\n')}</title>
        <rect x={rx} y={ry} width={w} height={h} rx={10} fill="#fff" fillOpacity={0.94} stroke={tint(colour, 0.75)} filter="url(#radial-shadow-soft)" />
        <text x={tx} y={ty} textAnchor={place.anchor} fill="#0f172a" fontSize={14} fontWeight={600}>{label}</text>
        {sub && <text x={tx} y={ty + 17} textAnchor={place.anchor} fill="#64748b" fontSize={12}>{sub}</text>}
        <g className="radial-body">
          <circle className="radial-focus" r={NODE_R + 8} fill="none" stroke={colour} strokeWidth={2.5} opacity={0} />
          {clickable
            ? <circle r={NODE_R} fill={`url(#${gradientId(colour)})`} filter="url(#radial-shadow)" />
            : <circle r={NODE_R} fill="#fff" stroke={colour} strokeWidth={2.5} strokeDasharray="4 3" filter="url(#radial-shadow-soft)" />}
          <Glyph kind={n.kind === 'field' && clickable ? 'object' : n.kind} size={24} colour={clickable ? '#fff' : colour} />
          {n.badge && (
            <g transform={`translate(0 ${NODE_R - 1})`}>
              <rect x={-Math.max(18, n.badge.length * 3.6 + 8)} y={-9} width={Math.max(36, n.badge.length * 7.2 + 16)} height={18} rx={9}
                fill="#fff" stroke={colour} strokeWidth={1.25} />
              <text y={4} textAnchor="middle" fill={colour} fontSize={10.5} fontWeight={700}>{cut(n.badge, 10)}</text>
            </g>
          )}
        </g>
      </g>
    </g>
  )
}

/** The colours of the radial, explained. */
function Legend() {
  return (
    <Stack direction="row" sx={{ flexWrap: 'wrap', justifyContent: 'center', columnGap: 2.5, rowGap: 0.5, mt: 1.5 }} aria-label="Legend">
      {LEGEND.map((l) => (
        <Stack key={l.label} direction="row" spacing={0.75} sx={{ alignItems: 'center' }}>
          <Box sx={{ width: 12, height: 12, borderRadius: '50%', background: `linear-gradient(135deg, ${tint(l.colour, 0.28)}, ${l.colour})` }} />
          <Typography variant="caption" color="text.secondary">{l.label}</Typography>
        </Stack>
      ))}
      <Stack direction="row" spacing={0.75} sx={{ alignItems: 'center' }}>
        <Box sx={{ width: 12, height: 12, borderRadius: '50%', border: '2px dashed', borderColor: KIND_COLOURS.field }} />
        <Typography variant="caption" color="text.secondary">Plain field (opens nothing)</Typography>
      </Stack>
    </Stack>
  )
}

/** The same items as a list under the radial: full names, and easy to scan when there are many. */
function AroundList({ radial, onOpen }: { radial: Radial; onOpen: (n: MapNode) => void }) {
  const groups: { title: string; kinds: RadialKind[] }[] = [
    { title: 'Capabilities', kinds: ['capability'] }, { title: 'Endpoints', kinds: ['endpoint'] },
    { title: 'Objects', kinds: ['object', 'structure'] }, { title: 'Processing rules', kinds: ['rule'] }, { title: 'Fields', kinds: ['field'] },
  ]
  const { centre } = radial
  return (
    <Box sx={{ mt: 2 }}>
      {centre.detail && <Typography variant="body2" color="text.secondary" sx={{ textAlign: 'center', mb: 1.5 }}>{centre.detail}</Typography>}
      {groups.map((g) => {
        const items = radial.around.filter((n) => g.kinds.includes(n.kind))
        if (!items.length) return null
        const title = g.title === 'Capabilities' ? `${items[0].badge} capabilities linked to it` : `${g.title} (${items.length})`
        return (
          <Box key={g.title} sx={{ mb: 1.5 }}>
            <Typography variant="overline" color="text.secondary">{title}</Typography>
            <Box role="list" aria-label={g.title} sx={{ display: 'flex', flexWrap: 'wrap', gap: 0.75 }}>
              {items.map((n) => {
                const c = colourOf(n)
                const Icon = KIND_ICONS[n.kind]
                return (
                  <Tooltip key={n.key} title={n.sub ?? ''} disableHoverListener={!n.sub}>
                    <Chip role="listitem" size="small" variant="outlined" onClick={n.node ? () => onOpen(n.node!) : undefined}
                      icon={<Icon sx={{ fontSize: 16, color: `${c} !important` }} />}
                      label={`${n.badge && n.kind !== 'object' && n.kind !== 'structure' ? `${n.badge} · ` : ''}${n.label}`}
                      sx={{ borderColor: tint(c, 0.55), bgcolor: tint(c, 0.93), color: '#0f172a', fontWeight: 500,
                        borderStyle: n.node ? 'solid' : 'dashed', '&:hover': { bgcolor: tint(c, 0.85) } }} />
                  </Tooltip>
                )
              })}
            </Box>
          </Box>
        )
      })}
    </Box>
  )
}
