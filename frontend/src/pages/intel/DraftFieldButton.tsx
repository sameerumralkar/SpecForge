import { useNavigate } from 'react-router'
import { useMutation } from '@tanstack/react-query'
import { Button, type ButtonProps } from '@mui/material'
import { registry } from '../../api/registry'
import { useAccess } from '../../lib/access'
import { ErrorSummary } from '../../components/ErrorSummary'

/**
 * Drafts a canonical field from chosen discovered fields, then opens it. The draft is a proposal: its mappings to the
 * discovered fields wait for approval with it, and the discovered fields are never changed.
 */
export function DraftFieldButton({ fieldIds, label, variant = 'text' }: { fieldIds: string[]; label: string; variant?: ButtonProps['variant'] }) {
  const navigate = useNavigate()
  const access = useAccess()
  const draft = useMutation({
    mutationFn: () => registry.fieldFromDiscovered(fieldIds),
    onSuccess: (r) => navigate(`/intel/registry/fields/${r.detail.summary.id}`, { state: { notes: r.notes } }),
  })
  if (!access.can('CANONICAL_EDIT')) return null
  return (
    <>
      <Button size="small" variant={variant} disabled={draft.isPending || fieldIds.length === 0} onClick={() => draft.mutate()}>{label}</Button>
      {draft.error ? <ErrorSummary error={draft.error} /> : null}
    </>
  )
}
