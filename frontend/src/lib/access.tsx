import { createContext, useContext } from 'react'
import { useMe } from '../api/hooks'
import type { Feature, Me, Project } from '../api/types'

/** Sign-in off (or not known yet): one person who may do everything, with no approval. */
export const LOCAL_ME: Me = { authEnabled: false, approval: false, signedIn: true, user: null, methods: [] }

const EDIT_FEATURES: Feature[] = ['PROJECT_SETTINGS', 'CAPABILITY_EDIT', 'ENDPOINT_EDIT', 'RULE_EDIT', 'OBJECT_EDIT',
  'FIELD_INVENTORY_EDIT', 'ERROR_CODE_EDIT', 'LIBRARY_EDIT']

/** What the signed-in person may do. Without sign-in, everything. */
export function useAccess() {
  const me = useMe().data ?? LOCAL_ME
  const on = me.authEnabled
  const can = (feature: Feature) => !on || !!me.user?.features.includes(feature)
  return {
    me,
    user: me.user,
    can,
    /** Any of the features. */
    canAny: (...features: Feature[]) => features.some(can),
    /** Four-eyes approval is on. */
    approval: on && me.approval,
    /** Edits to live projects need approval for this person. */
    needsApproval: on && me.approval && !can('DIRECT_EDIT'),
    canDesign: !on || EDIT_FEATURES.some(can),
    isMe: (username: string | null | undefined) => !on || (!!username && username.toLowerCase() === me.user?.username.toLowerCase()),
  }
}

/** Whether the project in view can be edited, and why not. */
export interface EditLock {
  locked: boolean
  reason: string | null
}

export const UNLOCKED: EditLock = { locked: false, reason: null }
export const EditLockContext = createContext<EditLock>(UNLOCKED)
export const useEditLock = () => useContext(EditLockContext)

/** Works out the lock for a project: live projects under approval, other people's working copies, submitted changes, viewers. */
export function useProjectLock(project: Project | undefined): EditLock {
  const access = useAccess()
  if (!project) return UNLOCKED
  if (!access.canDesign) return { locked: true, reason: 'Your role lets you view, not change.' }
  if (!access.approval) return UNLOCKED
  const change = project.openChange
  if (project.draft) {
    if (!change) return { locked: true, reason: 'This working copy\'s change is closed.' }
    if (!access.isMe(change.maker)) return { locked: true, reason: `This is ${change.maker}'s working copy: only they can change it.` }
    if (change.status === 'SUBMITTED') return { locked: true, reason: 'Submitted for approval: withdraw the change to edit again.' }
    return UNLOCKED
  }
  if (access.can('DIRECT_EDIT')) return UNLOCKED
  return { locked: true, reason: 'This project is live: start a change to edit a working copy.' }
}
