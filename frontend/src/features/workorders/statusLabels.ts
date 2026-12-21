import type { WorkOrderStatus } from '../../api/types'

/** How each work order status is named on screen (badges, filters). */
export const STATUS_LABELS: Readonly<Record<WorkOrderStatus, string>> = {
  APPOINTMENT: 'Appointment',
  WORK_ORDER: 'Work order',
  IN_PROGRESS: 'In progress',
  ON_HOLD: 'On hold',
  READY: 'Ready',
  PAID: 'Paid',
  CLOSED: 'Closed',
  CANCELLED: 'Cancelled',
}
