import { useState } from 'react'
import { useNavigate } from 'react-router'
import { Chip, ListItemText, Menu, MenuItem, Snackbar, Tooltip } from '@mui/material'
import VerifiedOutlinedIcon from '@mui/icons-material/VerifiedOutlined'
import { useQueryClient } from '@tanstack/react-query'
import { registry } from '../../api/registry'
import { lineageLink } from '../../api/lineage'
import { useAccess } from '../../lib/access'
import type { FieldDefinition } from '../../api/types'

/**
 * A field inventory entry copied from a canonical field: which version, whether the project changed it since, and
 * whether a newer version was approved. Its menu opens the canonical field, moves the entry to the newer version, or
 * unlinks it (the entry stays, as the project's own).
 */
export function CanonicalFieldMark({ projectId, definition }: { projectId: string; definition: FieldDefinition }) {
  const link = definition.canonical
  const navigate = useNavigate()
  const client = useQueryClient()
  const [anchor, setAnchor] = useState<HTMLElement | null>(null)
  const [message, setMessage] = useState<string | null>(null)
  const intel = useAccess().can('INTEL_VIEW')
  if (!link) return null
  const newer = link.latestVersion != null && link.latestVersion > link.version
  const label = `Canonical v${link.version}${link.modified ? ' · changed' : ''}${newer ? ` · v${link.latestVersion} available` : ''}`

  const run = async (action: () => Promise<unknown>, done: string) => {
    setAnchor(null)
    try {
      await action()
      setMessage(done)
      await client.invalidateQueries({ queryKey: ['projects', projectId] })
      await client.invalidateQueries({ queryKey: ['canonical'] })
    } catch (e) {
      setMessage(e instanceof Error ? e.message : String(e))
    }
  }

  return (
    <>
      <Tooltip title={`Copied from the canonical field ${link.name ?? ''} v${link.version}`
        + (link.modified ? '; changed in this project since' : '') + (newer ? `; v${link.latestVersion} is approved` : '')}>
        <Chip size="small" variant="outlined" color={newer || link.modified ? 'warning' : 'secondary'} label={label}
          icon={<VerifiedOutlinedIcon sx={{ fontSize: '14px !important' }} />} onClick={(e) => setAnchor(e.currentTarget)}
          aria-label={`${definition.field.name}: ${label}`} sx={{ height: 20, fontSize: 11, mr: 0.5 }} />
      </Tooltip>
      <Menu anchorEl={anchor} open={!!anchor} onClose={() => setAnchor(null)}>
        <MenuItem onClick={() => { setAnchor(null); navigate(`/intel/registry/fields/${link.fieldId}`) }}>
          <ListItemText primary="Open the canonical field" />
        </MenuItem>
        {intel && (
          <MenuItem onClick={() => { setAnchor(null); navigate(lineageLink('PROJECT_FIELD', definition.id)) }}>
            <ListItemText primary="Lineage" secondary="From the repositories to this copy" />
          </MenuItem>
        )}
        {newer && (
          <MenuItem onClick={() => run(() => registry.updateFieldCopy(projectId, definition.id, link.modified),
            `${definition.field.name} is now v${link.latestVersion}`)}>
            <ListItemText primary={`Update to v${link.latestVersion}`}
              secondary={link.modified ? 'Replaces the changes made in this project' : undefined} />
          </MenuItem>
        )}
        <MenuItem onClick={() => run(() => registry.unlinkFieldCopy(projectId, definition.id), `${definition.field.name} is now the project's own`)}>
          <ListItemText primary="Unlink" secondary="Keep the field as the project's own" />
        </MenuItem>
      </Menu>
      <Snackbar open={!!message} autoHideDuration={6000} onClose={() => setMessage(null)} message={message} />
    </>
  )
}
