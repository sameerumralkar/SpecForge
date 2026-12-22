import { useSyncExternalStore } from 'react'
import { useMediaQuery, type PaletteMode } from '@mui/material'

/** Light colours (Linen & Leaf, the default), dark ones, or whatever this computer is set to. Remembered in this browser. */
export type ColorModeChoice = 'system' | 'light' | 'dark'

const KEY = 'color-mode'
const listeners = new Set<() => void>()

function read(): ColorModeChoice {
  try {
    const v = localStorage.getItem(KEY)
    return v === 'dark' || v === 'system' ? v : 'light'
  } catch {
    return 'light'
  }
}

let choice = read()

export function setColorMode(value: ColorModeChoice) {
  choice = value
  try {
    if (value === 'light') localStorage.removeItem(KEY)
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
