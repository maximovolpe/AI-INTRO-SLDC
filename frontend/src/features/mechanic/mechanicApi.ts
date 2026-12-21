import { apiPut, apiRequest } from '../../api/client'
import type { PageQuery, PageResponse, Role, WorkOrderStatus } from '../../api/types'
import type { WorkOrderDetail } from '../workorders/workOrdersApi'

/** `DiagnosticNotesRequest.MAX_LENGTH`, the size of `work_order.diagnostic_notes`. */
export const NOTES_MAX = 4000

/** Statuses in which staff may change notes and add photos (`WorkOrderStateMachine.isDiagnosticsEditableBy`). */
const DIAGNOSTICS_EDITABLE: readonly WorkOrderStatus[] = ['APPOINTMENT', 'WORK_ORDER', 'IN_PROGRESS', 'ON_HOLD', 'READY']

/** Mirrors `WorkOrderStateMachine.isDiagnosticsEditableBy(role, status)`; the server decides in the end. */
export function diagnosticsEditableBy(role: Role, status: WorkOrderStatus): boolean {
  return role !== 'CUSTOMER' && DIAGNOSTICS_EDITABLE.includes(status)
}

function orderPath(orderId: number): string {
  return `/api/work-orders/${String(orderId)}`
}

/**
 * `PUT /api/work-orders/{id}/diagnostic-notes` (ADMIN and the assigned MECHANIC). A blank or `null` text clears the
 * notes; the answer is the order detail.
 */
export function saveDiagnosticNotes(orderId: number, notes: string | null): Promise<WorkOrderDetail> {
  return apiPut<WorkOrderDetail>(`${orderPath(orderId)}/diagnostic-notes`, { notes })
}

/** `service/dto/WorkOrderPhotoResponse`; `uploadedBy` is the login name of the uploader. */
export interface WorkOrderPhoto {
  id: number
  contentType: string
  uploadedAt: string
  uploadedBy: string
}

/** The order's photos, newest first by default (`uploadedAt,desc`); staff only. */
export function listOrderPhotos(orderId: number, query: PageQuery, signal?: AbortSignal): Promise<PageResponse<WorkOrderPhoto>> {
  return apiRequest<PageResponse<WorkOrderPhoto>>(`${orderPath(orderId)}/photos`, {
    query: { page: query.page, size: query.size, sort: query.sort },
    signal,
  })
}

/** Multipart with one part named `file`; the server answers 201 with the photo's metadata. */
export function uploadOrderPhoto(orderId: number, file: File): Promise<WorkOrderPhoto> {
  const body = new FormData()
  body.append('file', file)
  return apiRequest<WorkOrderPhoto>(`${orderPath(orderId)}/photos`, { method: 'POST', body })
}

/** The image bytes; the endpoint needs the bearer token, so it cannot be an `<img src>`. */
export function getOrderPhoto(orderId: number, photoId: number, signal?: AbortSignal): Promise<Blob> {
  return apiRequest<Blob>(`${orderPath(orderId)}/photos/${String(photoId)}`, { signal, responseType: 'blob' })
}
