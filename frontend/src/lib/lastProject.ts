const KEY = 'last-project'

/** The project you last had open, so the landing page opens on it. */
export const lastProject = (): string | null => {
  try { return localStorage.getItem(KEY) } catch { return null }
}

export const rememberProject = (id: string) => {
  try { localStorage.setItem(KEY, id) } catch { /* private mode: nothing to remember */ }
}
