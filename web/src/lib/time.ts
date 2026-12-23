/** 65 becomes "1:05". Longer times drop the seconds: "3h 12m", "2d 4h". */
export function formatRemaining(seconds: number): string {
  const minutes = Math.floor(seconds / 60)
  const hours = Math.floor(minutes / 60)
  const days = Math.floor(hours / 24)
  if (days > 0) return `${days}d ${hours % 24}h`
  if (hours > 0) return `${hours}h ${minutes % 60}m`
  return `${minutes}:${String(seconds % 60).padStart(2, '0')}`
}

const dateTime = new Intl.DateTimeFormat('en-US', {
  month: 'short',
  day: 'numeric',
  hour: 'numeric',
  minute: '2-digit',
})
const clockTime = new Intl.DateTimeFormat('en-US', { timeStyle: 'medium' })

export const formatDateTime = (iso: string) => dateTime.format(new Date(iso))
export const formatClockTime = (iso: string) => clockTime.format(new Date(iso))
