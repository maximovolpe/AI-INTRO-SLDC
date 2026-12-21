import { useEffect, useState } from 'react'
import { Link, useNavigate, useSearchParams } from 'react-router'
import { Pagination } from '../../layout/Pagination'
import { errorMessage, pageNumberFrom } from '../../layout/usePagedList'
import { isSearchable, search, SEARCH_MAX_LENGTH, SEARCH_MIN_LENGTH, type SearchResponse } from './searchApi'
import { PHONE_MATCH_HINT, SEARCH_PAGE_SIZE, searchPath } from './searchParams'
import { TableScroll } from '../../layout/TableScroll'

type LoadResult = { key: string; response: SearchResponse } | { key: string; error: string }

function vehicleName(vehicle: { make: string; model: string; modelYear: number | null }): string {
  return vehicle.modelYear === null
    ? `${vehicle.make} ${vehicle.model}`
    : `${vehicle.make} ${vehicle.model} (${String(vehicle.modelYear)})`
}

/**
 * `/search?q=<text>&page=<n>` (ADMIN): customers and vehicles matching the text, in two groups. The server pages both
 * lists with the same page and size, so one Previous / Next pair moves both groups and the page count is the larger of
 * the two. Every result links to its card.
 */
export function SearchResultsPage() {
  const navigate = useNavigate()
  const [params] = useSearchParams()
  const text = (params.get('q') ?? '').trim()
  const pageNumber = pageNumberFrom(params)
  const searchable = isSearchable(text)
  const [reloadCount, setReloadCount] = useState(0)
  const [result, setResult] = useState<LoadResult | null>(null)

  const loadKey = `${text}\n${String(pageNumber)}\n${String(reloadCount)}`

  useEffect(() => {
    if (!searchable) return
    const controller = new AbortController()
    search(text, { page: pageNumber - 1, size: SEARCH_PAGE_SIZE }, controller.signal).then(
      (response) => {
        setResult({ key: loadKey, response })
      },
      (error: unknown) => {
        if (controller.signal.aborted) return
        setResult({ key: loadKey, error: errorMessage(error, 'The search failed. Please try again.') })
      },
    )
    return () => {
      controller.abort()
    }
  }, [loadKey, searchable, text, pageNumber])

  const current = result !== null && result.key === loadKey ? result : null
  const loadError = current !== null && 'error' in current ? current.error : null
  const response = current !== null && 'response' in current ? current.response : null

  return (
    <section aria-labelledby="search-title" className="page">
      <div className="page-header">
        <h1 id="search-title">{text.length > 0 ? `Search results for "${text}"` : 'Search'}</h1>
      </div>
      <p className="field-hint">
        Customers are found by a part of their name or by the start of their phone number; vehicles by the start of
        their VIN or license plate.
      </p>
      <p className="field-hint" id="phone-match-hint">
        {PHONE_MATCH_HINT}
      </p>

      {!searchable && (
        <p role="alert" className="form-error">
          {text.length > SEARCH_MAX_LENGTH
            ? `Use at most ${String(SEARCH_MAX_LENGTH)} characters.`
            : `Type at least ${String(SEARCH_MIN_LENGTH)} characters in the search box.`}
        </p>
      )}

      {searchable && current === null && <p role="status">Searching...</p>}
      {loadError !== null && (
        <div role="alert" className="form-error">
          <p>{loadError}</p>
          <button
            type="button"
            onClick={() => {
              setReloadCount((count) => count + 1)
            }}
          >
            Try again
          </button>
        </div>
      )}

      {response !== null && (
        <SearchResults
          text={text}
          response={response}
          pageNumber={pageNumber}
          onPage={(target) => {
            void navigate(searchPath(text, target))
          }}
        />
      )}
    </section>
  )
}

interface SearchResultsProps {
  text: string
  response: SearchResponse
  pageNumber: number
  onPage: (pageNumber: number) => void
}

function SearchResults({ text, response, pageNumber, onPage }: SearchResultsProps) {
  const { customers, vehicles } = response
  if (customers.totalElements === 0 && vehicles.totalElements === 0) {
    return <p>No customers or vehicles match &quot;{text}&quot;.</p>
  }
  const totalPages = Math.max(customers.totalPages, vehicles.totalPages)

  return (
    <>
      <section aria-labelledby="customer-results-title">
        <h2 id="customer-results-title">Customers ({customers.totalElements})</h2>
        {customers.content.length === 0 ? (
          <p>{customers.totalElements === 0 ? 'No customers match.' : 'No more customers on this page.'}</p>
        ) : (
          <TableScroll>
            <table className="data-table" aria-labelledby="customer-results-title">
              <thead>
                <tr>
                  <th scope="col">Name</th>
                  <th scope="col">Phone</th>
                  <th scope="col">Email</th>
                </tr>
              </thead>
              <tbody>
                {customers.content.map((customer) => (
                  <tr key={customer.id}>
                    <td>
                      <Link to={`/customers/${String(customer.id)}`}>{customer.fullName}</Link>
                    </td>
                    <td>{customer.phone}</td>
                    <td>{customer.email ?? ''}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </TableScroll>
        )}
      </section>

      <section aria-labelledby="vehicle-results-title">
        <h2 id="vehicle-results-title">Vehicles ({vehicles.totalElements})</h2>
        {vehicles.content.length === 0 ? (
          <p>{vehicles.totalElements === 0 ? 'No vehicles match.' : 'No more vehicles on this page.'}</p>
        ) : (
          <TableScroll>
            <table className="data-table" aria-labelledby="vehicle-results-title">
              <thead>
                <tr>
                  <th scope="col">Vehicle</th>
                  <th scope="col">License plate</th>
                  <th scope="col">VIN</th>
                  <th scope="col">Owner</th>
                </tr>
              </thead>
              <tbody>
                {vehicles.content.map((vehicle) => (
                  <tr key={vehicle.id}>
                    <td>
                      <Link to={`/vehicles/${String(vehicle.id)}`}>{vehicleName(vehicle)}</Link>
                    </td>
                    <td>{vehicle.licensePlate}</td>
                    <td>{vehicle.vin}</td>
                    <td>
                      <Link to={`/customers/${String(vehicle.customerId)}`}>{vehicle.ownerName}</Link>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </TableScroll>
        )}
      </section>

      {totalPages > 1 && (
        <Pagination
          pageNumber={pageNumber}
          page={{
            content: [],
            page: pageNumber - 1,
            size: customers.size,
            totalElements: customers.totalElements + vehicles.totalElements,
            totalPages,
          }}
          loading={false}
          noun={{ one: 'result', many: 'results' }}
          onPage={onPage}
        />
      )}
    </>
  )
}
