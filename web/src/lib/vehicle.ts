export type BodyStyle = 'sedan' | 'coupe' | 'hatchback' | 'suv' | 'pickup' | 'van'
export type DamageZone = 'front' | 'rear' | 'side' | 'top'

const STYLES: [RegExp, BodyStyle][] = [
  [/\b(pickup|truck|crew cab)\b/i, 'pickup'],
  [/\b(van|minivan)\b/i, 'van'],
  [/\b(suv|crossover|4x4)\b/i, 'suv'],
  [/\b(hatchback|hatch)\b/i, 'hatchback'],
  [/\b(coupe|roadster)\b/i, 'coupe'],
]

/** The API has no body style, so the drawing is picked from words in the listing. */
export function bodyStyleOf(text: string): BodyStyle {
  return STYLES.find(([words]) => words.test(text))?.[1] ?? 'sedan'
}

const ZONES: [RegExp, DamageZone][] = [
  [/\bfront\b/i, 'front'],
  [/\brear\b/i, 'rear'],
  [/\b(side|door|doors)\b/i, 'side'],
  [/\b(hail|roof|top)\b/i, 'top'],
]

/** Which part of the drawing to shade, or null when the report names no place on the body. */
export function damageZoneOf(damage: string): DamageZone | null {
  return ZONES.find(([words]) => words.test(damage))?.[1] ?? null
}
