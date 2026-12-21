import { useState, type SubmitEvent } from 'react'
import { ApiError } from '../../api/errors'
import type { Role } from '../../api/types'
import { errorMessage } from '../../layout/usePagedList'
import type { WorkOrderDetail } from '../workorders/workOrdersApi'
import { diagnosticsEditableBy, NOTES_MAX, saveDiagnosticNotes } from './mechanicApi'

interface DiagnosticNotesPanelProps {
  order: WorkOrderDetail
  role: Role
  /** Called with the order detail the server answers after a save. */
  onSaved: (order: WorkOrderDetail) => void
}

/**
 * The diagnostic notes of an order (staff only; a customer never receives them). Editable while the server would accept
 * a change (before Paid); a blank text clears the notes. The text is trimmed like the server does before its length check.
 */
export function DiagnosticNotesPanel({ order, role, onSaved }: DiagnosticNotesPanelProps) {
  const saved = order.diagnosticNotes ?? ''
  const [text, setText] = useState(saved)
  const [fieldError, setFieldError] = useState<string | undefined>(undefined)
  const [problem, setProblem] = useState<string | null>(null)
  const [saving, setSaving] = useState(false)
  const editable = diagnosticsEditableBy(role, order.status)
  const trimmed = text.trim()

  async function submit(event: SubmitEvent<HTMLFormElement>) {
    event.preventDefault()
    setProblem(null)
    if (trimmed.length > NOTES_MAX) {
      setFieldError(`The notes may hold at most ${String(NOTES_MAX)} characters.`)
      return
    }
    setFieldError(undefined)
    setSaving(true)
    try {
      onSaved(await saveDiagnosticNotes(order.id, trimmed === '' ? null : trimmed))
    } catch (failure) {
      if (failure instanceof ApiError) setFieldError(failure.fieldError('notes'))
      setProblem(errorMessage(failure, 'Saving the notes failed. Please try again.'))
      setSaving(false)
    }
  }

  return (
    <section aria-labelledby="notes-title" className="account-panel">
      <h2 id="notes-title">Diagnostic notes</h2>
      {!editable ? (
        <>
          <p>{saved === '' ? 'No notes.' : saved}</p>
          <p className="notice">Notes can no longer be changed once the order is paid, closed or cancelled.</p>
        </>
      ) : (
        <form
          className="entity-form"
          aria-label="Diagnostic notes"
          noValidate
          onSubmit={(event) => {
            void submit(event)
          }}
        >
          {problem !== null && (
            <p role="alert" className="form-error">
              {problem}
            </p>
          )}
          <div className="form-field">
            <label htmlFor="order-notes">Notes</label>
            <textarea
              id="order-notes"
              rows={6}
              value={text}
              aria-invalid={fieldError !== undefined}
              aria-describedby={fieldError === undefined ? 'order-notes-hint' : 'order-notes-hint order-notes-error'}
              onChange={(event) => {
                setText(event.target.value)
              }}
            />
            <span id="order-notes-hint" className="field-hint">
              Visible to staff only, never to the customer. At most {NOTES_MAX} characters; leave empty to clear.
            </span>
            {fieldError !== undefined && (
              <p id="order-notes-error" className="field-error">
                {fieldError}
              </p>
            )}
          </div>
          <div className="form-actions">
            <button type="submit" disabled={saving || trimmed === saved}>
              {saving ? 'Saving...' : 'Save notes'}
            </button>
          </div>
        </form>
      )}
    </section>
  )
}
