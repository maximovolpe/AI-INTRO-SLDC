import { useEffect, useRef, type KeyboardEvent, type ReactNode } from 'react'

interface ModalProps {
  labelledBy: string
  describedBy: string
  /** Called when the user presses Escape. Pass `undefined` while the dialog must not be dismissed (for example while saving). */
  onDismiss: (() => void) | undefined
  children: ReactNode
}

const FOCUSABLE = 'a[href], button:not(:disabled), input:not(:disabled), select:not(:disabled), textarea:not(:disabled), [tabindex]:not([tabindex="-1"])'

/**
 * A confirmation dialog shown over the page: it keeps Tab inside, closes on Escape and gives focus back to what had it
 * before. The first control to focus is chosen by the caller with `autoFocus`, so the safe answer ("Back") gets it.
 */
export function Modal({ labelledBy, describedBy, onDismiss, children }: ModalProps) {
  const box = useRef<HTMLDivElement>(null)

  useEffect(() => {
    const opener = document.activeElement
    return () => {
      if (opener instanceof HTMLElement && opener.isConnected) opener.focus()
    }
  }, [])

  function onKeyDown(event: KeyboardEvent<HTMLDivElement>) {
    if (event.key === 'Escape' && onDismiss !== undefined) {
      event.stopPropagation()
      onDismiss()
      return
    }
    if (event.key !== 'Tab' || box.current === null) return
    const controls = Array.from(box.current.querySelectorAll<HTMLElement>(FOCUSABLE))
    const first = controls.at(0)
    const last = controls.at(-1)
    if (first === undefined || last === undefined) {
      event.preventDefault()
      return
    }
    const active = document.activeElement
    if (event.shiftKey && (active === first || !box.current.contains(active))) {
      event.preventDefault()
      last.focus()
    } else if (!event.shiftKey && (active === last || !box.current.contains(active))) {
      event.preventDefault()
      first.focus()
    }
  }

  return (
    <div className="modal-backdrop">
      <div
        ref={box}
        role="alertdialog"
        aria-modal="true"
        aria-labelledby={labelledBy}
        aria-describedby={describedBy}
        className="dialog"
        onKeyDown={onKeyDown}
      >
        {children}
      </div>
    </div>
  )
}
