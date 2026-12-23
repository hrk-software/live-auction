import { expect, it } from 'vitest'
import { contentSecurityPolicy } from '../../vite.config'
import filter from '../../../app/src/main/java/dev/liveauction/app/web/SecurityHeadersFilter.java?raw'

it('previews with the policy that the server sends', () => {
  const directives = [...filter.matchAll(/"([a-z-]+ '(?:self|none)')"/g)].map((match) => match[1])
  expect(contentSecurityPolicy).toBe(directives.join('; '))
})
