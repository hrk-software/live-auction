import { cleanup } from '@testing-library/react'
import { afterEach, vi } from 'vitest'

window.scrollTo = () => {}

afterEach(() => {
  cleanup()
  sessionStorage.clear()
  vi.unstubAllGlobals()
  vi.useRealTimers()
})
