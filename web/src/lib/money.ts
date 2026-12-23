/** Largest bid the server accepts: $100,000,000. */
export const MAX_BID_CENTS = 100_000_000_00

const AMOUNT = /^\$?\s*(\d{1,3}(?:,\d{3})+|\d+)(?:\.(\d{1,2}))?$/

/**
 * Turns what someone typed into whole cents, or null if it is not a usable amount.
 * The digits are joined as text ("12.5" becomes "1250"), so no decimal arithmetic can round them.
 */
export function parseMoney(text: string): number | null {
  const match = AMOUNT.exec(text.trim())
  if (!match) return null
  const dollars = match[1]!.replaceAll(',', '')
  const cents = Number(dollars + (match[2] ?? '').padEnd(2, '0'))
  return cents > 0 && cents <= MAX_BID_CENTS ? cents : null
}

const wholeDollars = new Intl.NumberFormat('en-US')

/** 525000 becomes "$5,250". Cents are shown only when there are any. */
export function formatMoney(cents: number): string {
  const rest = cents % 100
  const dollars = wholeDollars.format((cents - rest) / 100)
  return rest === 0 ? `$${dollars}` : `$${dollars}.${String(rest).padStart(2, '0')}`
}
