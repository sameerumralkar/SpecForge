/**
 * The languages SpecForge keeps text in: English, the main text of everything, and translations typed in by people
 * (SpecForge never sends text to a translation service).
 */
export const LANGUAGES = [
  { tag: 'th', name: 'Thai', native: 'ไทย' },
  { tag: 'id', name: 'Bahasa Indonesia', native: 'Bahasa Indonesia' },
  { tag: 'ms', name: 'Malay', native: 'Bahasa Melayu' },
  { tag: 'zh-CN', name: 'Chinese (Simplified)', native: '简体中文' },
  { tag: 'vi', name: 'Vietnamese', native: 'Tiếng Việt' },
] as const

export type LanguageTag = (typeof LANGUAGES)[number]['tag']

/** Translations by language, then property: { th: { message: '…' } }. */
export type Translations = Record<string, Record<string, string>>

/** How many of the languages have every one of these properties. */
export function translatedCount(t: Translations | null | undefined, properties: string[]): number {
  return LANGUAGES.filter((l) => properties.every((p) => (t?.[l.tag]?.[p] ?? '').trim() !== '')).length
}
