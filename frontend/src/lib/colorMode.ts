import { useSyncExternalStore } from 'react'
import { useMediaQuery, type PaletteMode } from '@mui/material'

/** Light or dark colours, or whatever this computer is set to (the default). Remembered in this browser. */
export type ColorModeChoice = 'system' | 'light' | 'dark'

const KEY = 'color-mode'
const listeners = new Set<() => void>()

function read(): ColorModeChoice {
  try {
    const v = localStorage.getItem(KEY)
    return v === 'light' || v === 'dark' ? v : 'system'
  } catch {
    return 'system'
  }
}

let choice = read()

export function setColorMode(value: ColorModeChoice) {
  choice = value
  try {
    if (value === 'system') localStorage.removeItem(KEY)
    else localStorage.setItem(KEY, value)
  } catch {
    // private mode: keep it for this page only
  }
  listeners.forEach((l) => l())
}

export function useColorModeChoice(): ColorModeChoice {
  return useSyncExternalStore((l) => { listeners.add(l); return () => listeners.delete(l) }, () => choice)
}

/** The colours in use: the choice, or this computer's setting. */
export function useColorMode(): PaletteMode {
  const choice = useColorModeChoice()
  const prefersDark = useMediaQuery('(prefers-color-scheme: dark)', { noSsr: true })
  return choice === 'system' ? (prefersDark ? 'dark' : 'light') : choice
}
