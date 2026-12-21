import type { ReactNode } from 'react'

/**
 * Lets a wide table scroll sideways inside its own box instead of pushing the whole page wider on a narrow screen.
 * It takes a tab stop so a keyboard user can scroll it with the arrow keys; it has no role, so the table keeps
 * its own accessible name.
 */
export function TableScroll({ children }: { children: ReactNode }) {
  return (
    <div className="table-scroll" tabIndex={0}>
      {children}
    </div>
  )
}
