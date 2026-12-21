import { useCallback } from 'react'
import { useSearchParams } from 'react-router'
import { useAuth } from '../../auth/useAuth'
import { Pagination } from '../../layout/Pagination'
import { pageNumberFrom, usePagedList } from '../../layout/usePagedList'
import { listVehicles } from '../vehicles/vehiclesApi'
import { NoCustomerRecord } from './CustomerOrdersPage'
import { TableScroll } from '../../layout/TableScroll'

export const MY_VEHICLES_PAGE_SIZE = 20

function VehicleList({ customerId }: { customerId: number }) {
  const [searchParams, setSearchParams] = useSearchParams()
  const pageNumber = pageNumberFrom(searchParams)

  const loader = useCallback(
    (signal: AbortSignal) =>
      listVehicles({ customerId }, { page: pageNumber - 1, size: MY_VEHICLES_PAGE_SIZE, sort: 'id' }, signal),
    [customerId, pageNumber],
  )
  const { page, loading, error, reload } = usePagedList(loader, 'Loading your vehicles failed. Please try again.')
  // The server lists only live vehicles the customer owns now; the client repeats that rule as a safety net.
  const vehicles = page === null ? [] : page.content.filter((vehicle) => !vehicle.deleted && vehicle.customerId === customerId)

  return (
    <>
      {loading && <p role="status">Loading your vehicles...</p>}
      {error !== null && (
        <div role="alert" className="form-error">
          <p>{error}</p>
          <button type="button" onClick={reload}>
            Try again
          </button>
        </div>
      )}
      {page !== null && !loading && vehicles.length === 0 && <p>No vehicles are registered under your name.</p>}
      {page !== null && vehicles.length > 0 && (
        <TableScroll>
          <table className="data-table" aria-labelledby="my-vehicles-title">
            <thead>
              <tr>
                <th scope="col">Vehicle</th>
                <th scope="col">License plate</th>
                <th scope="col">VIN</th>
                <th scope="col">Mileage</th>
                <th scope="col">Colour</th>
              </tr>
            </thead>
            <tbody>
              {vehicles.map((vehicle) => (
                <tr key={vehicle.id}>
                  <td>
                    {vehicle.make} {vehicle.model}
                    {vehicle.modelYear === null ? '' : ` (${String(vehicle.modelYear)})`}
                  </td>
                  <td>{vehicle.licensePlate}</td>
                  <td>{vehicle.vin}</td>
                  <td>{vehicle.mileage} km</td>
                  <td>{vehicle.color ?? '-'}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </TableScroll>
      )}
      {page !== null && page.totalPages > 1 && (
        <Pagination
          pageNumber={pageNumber}
          page={page}
          loading={loading}
          noun={{ one: 'vehicle', many: 'vehicles' }}
          onPage={(next) => {
            setSearchParams(next > 1 ? { page: String(next) } : {})
          }}
        />
      )}
    </>
  )
}

/**
 * `/portal/vehicles` (CUSTOMER): the vehicles the signed-in customer owns now, read-only. A vehicle sold to someone else
 * or deleted is not listed; its past orders stay under "My orders".
 */
export function MyVehiclesPage() {
  const { user } = useAuth()
  const customerId = user?.customerId ?? null
  return (
    <section aria-labelledby="my-vehicles-title" className="page">
      <div className="page-header">
        <h1 id="my-vehicles-title">My vehicles</h1>
      </div>
      {customerId === null ? <NoCustomerRecord /> : <VehicleList customerId={customerId} />}
    </section>
  )
}
