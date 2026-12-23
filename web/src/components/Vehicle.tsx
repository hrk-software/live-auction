import { useId } from 'react'
import type { BodyStyle, DamageZone } from '../lib/vehicle'

interface Drawing {
  body: string
  windows: string[]
  wheels: [number, number]
}

// Side views, front of the vehicle on the left, all on the same 320 x 112 canvas.
const DRAWINGS: Record<BodyStyle, Drawing> = {
  sedan: {
    body: 'M13 82C11 70 15 62 29 58L84 50C101 35 119 26 147 25L184 25C211 26 231 37 246 49L292 54C304 57 309 65 308 80C307 87 304 90 298 90L22 90C16 90 14 88 13 82Z',
    windows: ['M100 50C113 39 126 33 147 32L159 32L159 50Z', 'M166 32L184 32C204 33 218 40 231 50L166 50Z'],
    wheels: [72, 246],
  },
  coupe: {
    body: 'M12 82C10 71 15 64 30 60L98 53C116 38 134 30 158 29C196 29 226 39 254 53L294 58C305 61 309 68 308 80C307 87 304 90 298 90L22 90C16 90 13 88 12 82Z',
    windows: ['M114 53C127 42 140 37 158 36C190 36 213 42 236 53Z'],
    wheels: [72, 248],
  },
  hatchback: {
    body: 'M25 82C23 69 27 61 41 57L90 49C106 32 124 22 152 21L222 21C240 22 250 30 260 48L286 54C294 58 297 66 296 80C295 87 292 90 286 90L34 90C28 90 26 88 25 82Z',
    windows: ['M106 49C119 36 131 29 152 28L163 28L163 49Z', 'M170 28L218 28C230 29 237 36 243 49L170 49Z'],
    wheels: [82, 240],
  },
  suv: {
    body: 'M15 81C13 65 16 54 30 50L86 43C101 24 115 13 141 12L262 12C278 13 286 22 292 40L303 47C308 53 309 66 308 80C307 87 304 90 298 90L24 90C18 90 16 88 15 81Z',
    windows: ['M102 43C114 28 124 20 141 19L155 19L155 43Z', 'M162 19L214 19L214 43L162 43Z', 'M221 19L260 19C270 20 275 28 279 43L221 43Z'],
    wheels: [74, 250],
  },
  pickup: {
    body: 'M10 80C8 62 11 53 25 50L76 45C89 25 102 15 126 14L172 14C183 15 188 21 190 45L311 45C314 47 314 50 314 80C313 87 311 90 305 90L20 90C13 90 11 87 10 80Z',
    windows: ['M92 45C103 29 111 22 126 21L133 21L133 45Z', 'M140 21L170 21C176 22 179 27 180 45L140 45Z'],
    wheels: [68, 256],
  },
  van: {
    body: 'M16 81C14 63 18 53 34 47L66 38C82 18 97 8 122 7L286 7C301 8 307 17 308 34L308 80C307 87 304 90 298 90L26 90C19 90 17 88 16 81Z',
    windows: ['M80 40C94 23 105 15 122 14L134 14L134 40Z', 'M141 14L208 14L208 40L141 40Z', 'M215 14L282 14C292 15 297 21 298 40L215 40Z'],
    wheels: [74, 254],
  },
}

const ZONE_BOX: Record<DamageZone, { x: number; y: number; width: number; height: number }> = {
  front: { x: 0, y: 0, width: 84, height: 112 },
  rear: { x: 236, y: 0, width: 84, height: 112 },
  side: { x: 100, y: 48, width: 122, height: 64 },
  top: { x: 0, y: 0, width: 320, height: 48 },
}

/** A plain drawing with the reported damage area shaded. The text next to it says the same, so it is hidden from screen readers. */
export function Vehicle({ style, damage = null }: { style: BodyStyle; damage?: DamageZone | null }) {
  const id = useId()
  const { body, windows, wheels } = DRAWINGS[style]
  return (
    <svg className="vehicle" viewBox="0 0 320 112" aria-hidden="true" focusable="false">
      <defs>
        <clipPath id={`${id}body`}>
          <path d={body} />
        </clipPath>
        <pattern id={`${id}hatch`} width="7" height="7" patternUnits="userSpaceOnUse" patternTransform="rotate(45)">
          <rect className="vehicle-hatch" width="3" height="7" />
        </pattern>
      </defs>
      <ellipse className="vehicle-shadow" cx="160" cy="107" rx="150" ry="3" />
      <path className="vehicle-body" d={body} />
      {windows.map((shape) => (
        <path key={shape} className="vehicle-window" d={shape} />
      ))}
      {damage && <rect {...ZONE_BOX[damage]} fill={`url(#${id}hatch)`} clipPath={`url(#${id}body)`} />}
      {wheels.map((x) => (
        <g key={x}>
          <circle className="vehicle-arch" cx={x} cy="86" r="24" />
          <circle className="vehicle-tyre" cx={x} cy="87" r="20" />
          <circle className="vehicle-rim" cx={x} cy="87" r="10" />
        </g>
      ))}
    </svg>
  )
}
