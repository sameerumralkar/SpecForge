import { ApiError, type Duplicate } from '../api/client'

/** Thrown when someone was warned about a look-alike and chose not to save: nothing to report. */
export class DuplicateCancelled extends Error {
  constructor() {
    super('Not saved: it looked like a duplicate')
  }
}

type Ask = (what: string, duplicates: Duplicate[]) => Promise<boolean>

let ask: Ask = async () => false

/** The dialog host registers how to ask; see DuplicateDialogHost. */
export function setDuplicateAsker(fn: Ask) {
  ask = fn
}

/**
 * Saves, and if the server says it looks like a duplicate (409 with look-alikes), asks whether to save anyway.
 * {@code save(false)} is the first try; {@code save(true)} saves despite the look-alikes. Throws
 * {@link DuplicateCancelled} if the person decides not to.
 */
export async function saveChecked<T>(save: (allowDuplicate: boolean) => Promise<T>): Promise<T> {
  try {
    return await save(false)
  } catch (e) {
    if (e instanceof ApiError && e.status === 409 && e.duplicates.length > 0) {
      if (await ask(e.message.replace(/ looks like a duplicate:.*$/, ''), e.duplicates)) return save(true)
      throw new DuplicateCancelled()
    }
    throw e
  }
}

/** Errors worth showing: a cancelled duplicate isn't one. */
export const reportable = (e: unknown) => (e instanceof DuplicateCancelled ? null : e)
