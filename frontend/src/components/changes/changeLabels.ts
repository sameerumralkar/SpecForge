import type { ChangeKind, ApprovalStatus } from '../../api/types'

export const STATUS_LABEL: Record<ApprovalStatus, string> = {
  DRAFT: 'being worked on',
  SUBMITTED: 'waiting for approval',
  REJECTED: 'sent back',
  APPROVED: 'approved',
  CANCELLED: 'cancelled',
}

export const STATUS_COLOR: Record<ApprovalStatus, 'default' | 'info' | 'warning' | 'success' | 'error'> = {
  DRAFT: 'default',
  SUBMITTED: 'info',
  REJECTED: 'warning',
  APPROVED: 'success',
  CANCELLED: 'default',
}

export const KIND_LABEL: Record<ChangeKind, string> = {
  CREATE: 'New project',
  UPDATE: 'Change',
  DELETE: 'Deletion',
}
