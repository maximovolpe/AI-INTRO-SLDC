import { useState } from 'react'
import { Link, useParams } from 'react-router'
import { useAuth } from '../../auth/useAuth'
import { LoadedEntity } from '../../layout/LoadedEntity'
import { useEntity } from '../../layout/useEntity'
import { parseId } from '../catalog/catalogSupport'
import { StatusBadge } from '../customers/VisitTimeline'
import { LineItemsEditor } from '../workorders/LineItemsEditor'
import { STATUS_LABELS } from '../workorders/statusLabels'
import { TransitionPanel } from '../workorders/TransitionPanel'
import { orderVehicleLabel } from '../workorders/vehicleLabel'
import { getWorkOrder, type WorkOrderDetail } from '../workorders/workOrdersApi'
import { DiagnosticNotesPanel } from './DiagnosticNotesPanel'
import { diagnosticsEditableBy } from './mechanicApi'
import { OrderPhotosPanel } from './OrderPhotosPanel'

interface Saved {
  order: WorkOrderDetail
  /** Bumped when the line editor must start again from the server's lines (saved lines, new status). */
  linesVersion: number
  /** Bumped when the notes form must start again from the server's notes (saved notes). */
  notesVersion: number
  message: { kind: 'notice' | 'problem'; text: string } | null
}

function timeOrDash(iso: string | null) {
  return iso === null ? '-' : <time dateTime={iso}>{new Date(iso).toLocaleString()}</time>
}

/**
 * `/mechanic/orders/:id` (MECHANIC): the workspace of an assigned order. Status actions come from the server
 * (`allowed-transitions` lists only the mechanic's moves: start, hold, resume, ready), line items without a price field
 * (editable only while In progress or On hold), diagnostic notes and photos. No payments, no balance, no price override
 * and no customer or complaint editing: the backend refuses those to a mechanic anyway.
 */
export function MechanicOrderPage() {
  const { user } = useAuth()
  const id = parseId(useParams().id)
  const loaded = useEntity(id, getWorkOrder, 'Loading the work order failed.')
  const [saved, setSaved] = useState<Saved | null>(null)

  if (user === null) return null
  const role = user.role
  const current = saved !== null && saved.order.id === id ? saved : null
  const state = current === null ? loaded : { status: 'loaded' as const, value: current.order }
  const linesVersion = current?.linesVersion ?? 0
  const notesVersion = current?.notesVersion ?? 0
  const message = current?.message ?? null

  /** Shows the server's order; `restart` names the panels whose drafts must follow it (others keep what was typed). */
  function replace(order: WorkOrderDetail, next: Saved['message'], restart: { lines?: boolean; notes?: boolean }) {
    setSaved({
      order,
      linesVersion: linesVersion + (restart.lines === true ? 1 : 0),
      notesVersion: notesVersion + (restart.notes === true ? 1 : 0),
      message: next,
    })
  }

  return (
    <section aria-labelledby="mechanic-order-title" className="page">
      <h1 id="mechanic-order-title">{id === null ? 'Work order' : `Work order #${String(id)}`}</h1>
      <LoadedEntity id={id} state={state} what="work order" back={{ to: '/mechanic/orders', label: 'Back to my work orders' }}>
        {(order) => (
          <>
            {message !== null &&
              (message.kind === 'notice' ? (
                <p className="notice">{message.text}</p>
              ) : (
                <p role="alert" className="form-error">
                  {message.text}
                </p>
              ))}
            <dl className="details">
              <dt>Status</dt>
              <dd>
                <StatusBadge status={order.status} />
              </dd>
              <dt>Vehicle</dt>
              <dd>{orderVehicleLabel(order.vehicle)}</dd>
              <dt>VIN</dt>
              <dd>{order.vehicle.vin}</dd>
              <dt>Customer</dt>
              <dd>{order.customer.fullName}</dd>
              <dt>Complaint</dt>
              <dd>{order.complaint ?? 'None'}</dd>
              <dt>Intake</dt>
              <dd>{timeOrDash(order.intakeDate)}</dd>
              <dt>Started</dt>
              <dd>{timeOrDash(order.startedAt)}</dd>
              <dt>Ready</dt>
              <dd>{timeOrDash(order.readyAt)}</dd>
            </dl>
            <TransitionPanel
              order={order}
              onTransitioned={(next) => {
                // A new status changes whether lines may be edited, so the line editor starts again.
                replace(next, { kind: 'notice', text: `The status is now ${STATUS_LABELS[next.status]}.` }, { lines: true })
              }}
            />
            <LineItemsEditor
              key={`lines-${String(linesVersion)}`}
              order={order}
              role={role}
              onSaved={(next, problem) => {
                replace(
                  next,
                  problem === null
                    ? { kind: 'notice', text: 'The services and parts were saved.' }
                    : { kind: 'problem', text: problem },
                  { lines: true },
                )
              }}
            />
            <DiagnosticNotesPanel
              key={`notes-${String(notesVersion)}`}
              order={order}
              role={role}
              onSaved={(next) => {
                replace(next, { kind: 'notice', text: 'The notes were saved.' }, { notes: true })
              }}
            />
            <OrderPhotosPanel orderId={order.id} editable={diagnosticsEditableBy(role, order.status)} />
            <p className="row-actions">
              <Link to="/mechanic/orders">Back to my work orders</Link>
            </p>
          </>
        )}
      </LoadedEntity>
    </section>
  )
}
