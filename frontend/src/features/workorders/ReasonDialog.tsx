import { useId, useState, type ReactNode, type SubmitEvent } from 'react'
import { Modal } from '../../layout/Modal'
import { REASON_MAX } from './workOrdersApi'

interface ReasonDialogProps {
  title: string
  description: ReactNode
  confirmLabel: string
  busy: boolean
  /** The server's answer to the last attempt (for example a 409 detail); the typed reason is kept. */
  error: string | null
  onConfirm: (reason: string) => void
  onCancel: () => void
}

/**
 * Asks for the reason a cancellation, a rollback or a payment removal needs. The reason is stored in the audit log, so
 * it must not be blank (checked here before anything is sent) and holds at most 1000 characters, as the server requires.
 */
export function ReasonDialog({ title, description, confirmLabel, busy, error, onConfirm, onCancel }: ReasonDialogProps) {
  const id = useId()
  const [reason, setReason] = useState('')
  const [reasonError, setReasonError] = useState<string | undefined>(undefined)

  function submit(event: SubmitEvent<HTMLFormElement>) {
    event.preventDefault()
    const trimmed = reason.trim()
    if (trimmed === '') {
      setReasonError('Enter a reason; it is stored in the audit log.')
      return
    }
    setReasonError(undefined)
    onConfirm(trimmed)
  }

  const describedBy = [`${id}-hint`, reasonError === undefined ? null : `${id}-error`].filter((part) => part !== null).join(' ')

  return (
    <Modal labelledBy={`${id}-title`} describedBy={`${id}-description`} onDismiss={busy ? undefined : onCancel}>
      <h2 id={`${id}-title`}>{title}</h2>
      <p id={`${id}-description`}>{description}</p>
      <form noValidate onSubmit={submit}>
        {error !== null && (
          <p role="alert" className="form-error">
            {error}
          </p>
        )}
        <div className="form-field">
          <label htmlFor={`${id}-reason`}>Reason</label>
          <textarea
            id={`${id}-reason`}
            rows={3}
            maxLength={REASON_MAX}
            value={reason}
            aria-invalid={reasonError !== undefined}
            aria-describedby={describedBy}
            onChange={(event) => {
              setReason(event.target.value)
            }}
          />
          <span id={`${id}-hint`} className="field-hint">
            Required, at most {REASON_MAX} characters.
          </span>
          {reasonError !== undefined && (
            <p id={`${id}-error`} className="field-error">
              {reasonError}
            </p>
          )}
        </div>
        <div className="dialog-actions">
          <button type="submit" disabled={busy}>
            {busy ? 'Saving...' : confirmLabel}
          </button>
          <button type="button" autoFocus disabled={busy} onClick={onCancel}>
            Back
          </button>
        </div>
      </form>
    </Modal>
  )
}
