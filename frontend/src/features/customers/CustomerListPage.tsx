import { useEffect, useState } from 'react'
import { Link, useLocation, useSearchParams } from 'react-router'
import { ApiError } from '../../api/errors'
import type { PageResponse } from '../../api/types'
import { deleteCustomer, listCustomers, type Customer } from './customersApi'
import { Modal } from '../../layout/Modal'
import { TableScroll } from '../../layout/TableScroll'

export const CUSTOMER_PAGE_SIZE = 20

/** The visible page number (1-based) from `?page=`; anything that is not a positive integer means the first page. */
function pageNumberFrom(params: URLSearchParams): number {
  const raw = params.get('page')
  if (raw === null || !/^\d+$/.test(raw)) return 1
  const parsed = Number(raw)
  return parsed >= 1 ? parsed : 1
}

function errorMessage(error: unknown): string {
  return error instanceof ApiError ? error.message : 'Something went wrong. Please try again.'
}

/** A notice handed over by the form after a save, through the navigation state. */
function noticeFrom(state: unknown): string | null {
  if (typeof state === 'object' && state !== null && 'notice' in state && typeof state.notice === 'string') {
    return state.notice
  }
  return null
}

type LoadResult = { key: string; page: PageResponse<Customer> } | { key: string; error: string }

/**
 * ADMIN list of live customers, paged by the server. The page number lives in the address (`?page=2`), so reloads and
 * the back button keep it. Deleting asks for confirmation first and then reloads the page from the server.
 */
export function CustomerListPage() {
  const location = useLocation()
  const [searchParams, setSearchParams] = useSearchParams()
  const pageNumber = pageNumberFrom(searchParams)
  const [reloadCount, setReloadCount] = useState(0)
  const [result, setResult] = useState<LoadResult | null>(null)
  const [lastPage, setLastPage] = useState<PageResponse<Customer> | null>(null)
  const [pendingDelete, setPendingDelete] = useState<Customer | null>(null)
  const [deleting, setDeleting] = useState(false)
  const [actionError, setActionError] = useState<string | null>(null)
  const [notice, setNotice] = useState<string | null>(() => noticeFrom(location.state))

  const loadKey = `${String(pageNumber)}:${String(reloadCount)}`

  useEffect(() => {
    const controller = new AbortController()
    listCustomers({ page: pageNumber - 1, size: CUSTOMER_PAGE_SIZE }, controller.signal).then(
      (page) => {
        setResult({ key: loadKey, page })
        setLastPage(page)
      },
      (error: unknown) => {
        if (controller.signal.aborted) return
        setResult({ key: loadKey, error: errorMessage(error) })
      },
    )
    return () => {
      controller.abort()
    }
  }, [loadKey, pageNumber])

  const current = result !== null && result.key === loadKey ? result : null
  const loading = current === null
  const loadError = current !== null && 'error' in current ? current.error : null
  // While a page loads, the previous one stays visible so the table does not flicker after a delete.
  const page = loadError === null ? lastPage : null

  function goToPage(target: number) {
    setSearchParams(target <= 1 ? {} : { page: String(target) })
  }

  async function confirmDelete(customer: Customer) {
    setDeleting(true)
    setActionError(null)
    try {
      await deleteCustomer(customer.id)
      setPendingDelete(null)
      setNotice(`Customer ${customer.fullName} was deleted.`)
      // The last row of a later page is gone: show the page before it instead of an empty one.
      if (page !== null && page.content.length === 1 && pageNumber > 1) {
        goToPage(pageNumber - 1)
      } else {
        setReloadCount((count) => count + 1)
      }
    } catch (error) {
      setPendingDelete(null)
      setActionError(errorMessage(error))
    } finally {
      setDeleting(false)
    }
  }

  return (
    <section aria-labelledby="customers-title" className="page">
      <div className="page-header">
        <h1 id="customers-title">Customers</h1>
        <Link to="/customers/new" className="button-link">
          New customer
        </Link>
      </div>

      {notice !== null && (
        <p role="status" className="notice">
          {notice}
        </p>
      )}
      {actionError !== null && (
        <p role="alert" className="form-error">
          {actionError}
        </p>
      )}

      {pendingDelete !== null && (
        <Modal
          labelledBy="delete-title"
          describedBy="delete-description"
          onDismiss={deleting ? undefined : () => {
            setPendingDelete(null)
          }}
        >
          <h2 id="delete-title">Delete customer?</h2>
          <p id="delete-description">
            {pendingDelete.fullName} will be removed from the customer list. Their vehicles are deleted as well and their
            login is disabled. Existing work orders stay readable.
          </p>
          <div className="dialog-actions">
            <button
              type="button"
              className="button-danger"
              disabled={deleting}
              onClick={() => {
                void confirmDelete(pendingDelete)
              }}
            >
              {deleting ? 'Deleting...' : 'Delete'}
            </button>
            <button
              type="button"
              autoFocus
              disabled={deleting}
              onClick={() => {
                setPendingDelete(null)
              }}
            >
              Cancel
            </button>
          </div>
        </Modal>
      )}

      {loading && <p role="status">Loading customers...</p>}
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

      {page !== null && !loading && page.content.length === 0 && <p>No customers found.</p>}

      {page !== null && page.content.length > 0 && (
        <TableScroll>
          <table className="data-table" aria-labelledby="customers-title">
            <thead>
              <tr>
                <th scope="col">Name</th>
                <th scope="col">Phone</th>
                <th scope="col">Email</th>
                <th scope="col">Login</th>
                <th scope="col">Actions</th>
              </tr>
            </thead>
            <tbody>
              {page.content.map((customer) => (
                <tr key={customer.id}>
                  <td>
                    <Link to={`/customers/${String(customer.id)}`}>{customer.fullName}</Link>
                  </td>
                  <td>{customer.phone}</td>
                  <td>{customer.email ?? '-'}</td>
                  <td>
                    {customer.account === null
                      ? 'None'
                      : `${customer.account.username}${customer.account.enabled ? '' : ' (disabled)'}`}
                  </td>
                  <td className="row-actions">
                    <Link to={`/customers/${String(customer.id)}/edit`} aria-label={`Edit ${customer.fullName}`}>
                      Edit
                    </Link>
                    <button
                      type="button"
                      className="button-danger"
                      aria-label={`Delete ${customer.fullName}`}
                      disabled={deleting}
                      onClick={() => {
                        setActionError(null)
                        setPendingDelete(customer)
                      }}
                    >
                      Delete
                    </button>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </TableScroll>
      )}

      {page !== null && (
        <nav aria-label="Pagination" className="pagination">
          <button
            type="button"
            disabled={loading || pageNumber <= 1}
            onClick={() => {
              goToPage(pageNumber - 1)
            }}
          >
            Previous
          </button>
          <span>
            Page {pageNumber} of {Math.max(page.totalPages, 1)} ({page.totalElements}{' '}
            {page.totalElements === 1 ? 'customer' : 'customers'})
          </span>
          <button
            type="button"
            disabled={loading || pageNumber >= page.totalPages}
            onClick={() => {
              goToPage(pageNumber + 1)
            }}
          >
            Next
          </button>
        </nav>
      )}
    </section>
  )
}
