import { getCustomer } from '../customers/customersApi'

/** The owner as the vehicle screens show it; only the id is sent. */
export interface Owner {
  id: number
  fullName: string
}

export function parseId(raw: string | null | undefined): number | null {
  if (raw === undefined || raw === null || !/^\d+$/.test(raw)) return null
  const id = Number(raw)
  return Number.isSafeInteger(id) && id > 0 ? id : null
}

/** The owner's name for display; a failed lookup must not block the vehicle screens, so it falls back to the id. */
export async function loadOwner(customerId: number, signal?: AbortSignal): Promise<Owner & { deleted: boolean }> {
  try {
    const customer = await getCustomer(customerId, signal)
    return { id: customer.id, fullName: customer.fullName, deleted: customer.deleted }
  } catch (error) {
    if (signal?.aborted === true) throw error
    return { id: customerId, fullName: `Customer #${String(customerId)}`, deleted: false }
  }
}
