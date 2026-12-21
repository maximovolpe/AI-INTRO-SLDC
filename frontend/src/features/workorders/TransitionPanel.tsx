import { useEffect, useState } from 'react'
import { errorMessage } from '../../layout/usePagedList'
import { ReasonDialog } from './ReasonDialog'
import { STATUS_LABELS } from './statusLabels'
import {
  listAllowedTransitions,
  transitionWorkOrder,
  type AllowedTransition,
  type WorkOrderDetail,
} from './workOrdersApi'

/** The button text of a move; the target status is named where the kind alone does not say it. */
function transitionLabel(transition: AllowedTransition): string {
  const target = STATUS_LABELS[transition.to]
  switch (transition.kind) {
    case 'CANCEL':
      return 'Cancel work order'
    case 'HOLD':
      return 'Put on hold'
    case 'RESUME':
      return 'Resume work'
    case 'ROLLBACK':
      return `Roll back to ${target}`
    case 'FORWARD':
      return `Move to ${target}`
  }
}

type Loaded = { order: WorkOrderDetail; reloadCount: number } & (
  | { transitions: AllowedTransition[] }
  | { error: string }
)

interface TransitionPanelProps {
  order: WorkOrderDetail
  onTransitioned: (order: WorkOrderDetail) => void
}

/**
 * The status actions of an order, driven only by `GET .../allowed-transitions`: the server decides which moves exist for
 * the caller's role and which are blocked right now (shown disabled with the server's reason). Moves that need a reason
 * open a `ReasonDialog`. The list is loaded again for every new version of the order, because a payment or a line change
 * can block or unblock a move.
 */
export function TransitionPanel({ order, onTransitioned }: TransitionPanelProps) {
  const [reloadCount, setReloadCount] = useState(0)
  const [loaded, setLoaded] = useState<Loaded | null>(null)
  const [pending, setPending] = useState<AllowedTransition | null>(null)
  const [busy, setBusy] = useState(false)
  const [problem, setProblem] = useState<string | null>(null)

  useEffect(() => {
    const controller = new AbortController()
    listAllowedTransitions(order.id, controller.signal).then(
      (transitions) => {
        setLoaded({ order, reloadCount, transitions })
      },
      (error: unknown) => {
        if (controller.signal.aborted) return
        setLoaded({ order, reloadCount, error: errorMessage(error, 'Loading the status actions failed.') })
      },
    )
    return () => {
      controller.abort()
    }
  }, [order, reloadCount])

  const current = loaded !== null && loaded.order === order && loaded.reloadCount === reloadCount ? loaded : null

  function reload() {
    setReloadCount((count) => count + 1)
  }

  async function move(transition: AllowedTransition, reason?: string) {
    setBusy(true)
    setProblem(null)
    try {
      const next = await transitionWorkOrder(order.id, reason === undefined ? { to: transition.to } : { to: transition.to, reason })
      setPending(null)
      setBusy(false)
      onTransitioned(next)
    } catch (error) {
      setProblem(errorMessage(error, 'Changing the status failed. Please try again.'))
      setBusy(false)
      // The order may have changed meanwhile (for example a payment); ask the server again what is possible now.
      reload()
    }
  }

  return (
    <section aria-labelledby="transitions-title" className="account-panel">
      <h2 id="transitions-title">Status actions</h2>
      {current === null && <p role="status">Loading status actions...</p>}
      {current !== null && 'error' in current && (
        <div role="alert" className="form-error">
          <p>{current.error}</p>
          <button type="button" onClick={reload}>
            Try again
          </button>
        </div>
      )}
      {problem !== null && pending === null && (
        <p role="alert" className="form-error">
          {problem}
        </p>
      )}
      {current !== null && 'transitions' in current && current.transitions.length === 0 && (
        <p>No status changes are possible from {STATUS_LABELS[order.status]}.</p>
      )}
      {current !== null && 'transitions' in current && current.transitions.length > 0 && (
        <ul className="transition-actions" aria-label="Possible status changes">
          {current.transitions.map((transition) => {
            const reasonId = `transition-blocked-${transition.to}`
            return (
              <li key={`${transition.kind}-${transition.to}`}>
                <button
                  type="button"
                  disabled={busy || pending !== null || transition.blockedReason !== null}
                  aria-describedby={transition.blockedReason === null ? undefined : reasonId}
                  onClick={() => {
                    setProblem(null)
                    if (transition.requiresReason) {
                      setPending(transition)
                    } else {
                      void move(transition)
                    }
                  }}
                >
                  {transitionLabel(transition)}
                </button>
                {transition.blockedReason !== null && (
                  <span id={reasonId} className="field-hint">
                    {transition.blockedReason}
                  </span>
                )}
              </li>
            )
          })}
        </ul>
      )}
      {pending !== null && (
        <ReasonDialog
          title={`${transitionLabel(pending)}?`}
          description={`The order moves from ${STATUS_LABELS[order.status]} to ${STATUS_LABELS[pending.to]}. The reason is recorded in the audit log.`}
          confirmLabel={transitionLabel(pending)}
          busy={busy}
          error={problem}
          onConfirm={(reason) => {
            void move(pending, reason)
          }}
          onCancel={() => {
            setPending(null)
            setProblem(null)
          }}
        />
      )}
    </section>
  )
}
