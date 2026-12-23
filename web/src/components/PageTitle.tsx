import { useEffect, useRef } from 'react'

let firstPage = true

/** The page heading. Takes focus after navigation, so keyboard and screen reader users land on the new page. */
export function PageTitle({ children }: { children: string }) {
  const heading = useRef<HTMLHeadingElement>(null)
  useEffect(() => {
    document.title = `${children} | Live Auction`
  }, [children])
  useEffect(() => {
    if (!firstPage) {
      window.scrollTo(0, 0)
      heading.current?.focus({ preventScroll: true })
    }
    firstPage = false
  }, [])
  return <h1 ref={heading} tabIndex={-1}>{children}</h1>
}
