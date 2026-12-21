import { useCallback, useState, type ReactNode } from 'react'
import { Link, useLocation, useSearchParams } from 'react-router'
import type { PageQuery, PageResponse } from '../../api/types'
import { Modal } from '../../layout/Modal'
import { Pagination } from '../../layout/Pagination'
import { errorMessage, pageNumberFrom, usePagedList } from '../../layout/usePagedList'
import type { CatalogFilter } from './catalogApi'
import { activeFilterFrom, noticeFrom } from './catalogSupport'
import { TableScroll } from '../../layout/TableScroll'

export const CATALOG_PAGE_SIZE = 20

interface CatalogEntry {
  id: number
  name: string
  active: boolean
}

export interface CatalogColumn<T> {
  header: string
  /** An amount: right-aligned so the figures line up. */
  numeric?: boolean
  cell: (entry: T) => ReactNode
}

interface CatalogListProps<T extends CatalogEntry> {
  title: string
  noun: { one: string; many: string }
  /** Base path of the screens, e.g. `/services`; the form lives at `${basePath}/new` and `${basePath}/:id/edit`. */
  basePath: string
  newLabel: string
  columns: readonly CatalogColumn<T>[]
  /** How a row is named in buttons and notices, e.g. `OIL-CHANGE Oil change`. */
  describe: (entry: T) => string
  /** Must be a stable function (a module-level API call), otherwise every render would request again. */
  load: (filter: CatalogFilter, query: PageQuery, signal?: AbortSignal) => Promise<PageResponse<T>>
  /** Full-replacement update that flips only `active`. */
  setActive: (entry: T, active: boolean) => Promise<T>
  remove: (entry: T) => Promise<void>
}

/**
 * The shared ADMIN list of a price-list kind (services or parts): server-paged, filterable by active state, with
 * retire/reactivate (a full-replacement `PUT` with the other fields unchanged) and a confirmed hard delete that the
 * server refuses with 409 while work order lines reference the entry.
 */
export function CatalogList<T extends CatalogEntry>({
  title,
  noun,
  basePath,
  newLabel,
  columns,
  describe,
  load,
  setActive,
  remove,
}: CatalogListProps<T>) {
  const location = useLocation()
  const [searchParams, setSearchParams] = useSearchParams()
  const pageNumber = pageNumberFrom(searchParams)
  const active = activeFilterFrom(searchParams)
  const [pending, setPending] = useState<T | null>(null)
  const [busy, setBusy] = useState(false)
  const [actionError, setActionError] = useState<string | null>(null)
  const [notice, setNotice] = useState<string | null>(() => noticeFrom(location.state))

  const loader = useCallback(
    (signal: AbortSignal) => load({ active }, { page: pageNumber - 1, size: CATALOG_PAGE_SIZE }, signal),
    [load, active, pageNumber],
  )
  const { page, loading, error, reload } = usePagedList(loader, `Loading the ${noun.many} failed. Please try again.`)

  const titleId = `${basePath.slice(1)}-title`

  function updateAddress(nextPage: number, nextActive: boolean | undefined) {
    const params: Record<string, string> = {}
    if (nextActive !== undefined) params.active = String(nextActive)
    if (nextPage > 1) params.page = String(nextPage)
    setSearchParams(params)
  }

  async function toggleActive(entry: T) {
    setBusy(true)
    setActionError(null)
    setNotice(null)
    try {
      await setActive(entry, !entry.active)
      setNotice(`${describe(entry)} was ${entry.active ? 'retired' : 'reactivated'}.`)
      reload()
    } catch (failure) {
      setActionError(errorMessage(failure))
    } finally {
      setBusy(false)
    }
  }

  async function confirmDelete(entry: T) {
    setBusy(true)
    setActionError(null)
    setNotice(null)
    try {
      await remove(entry)
      setPending(null)
      setNotice(`${describe(entry)} was deleted.`)
      // The last row of a later page is gone: show the page before it instead of an empty one.
      if (page !== null && page.content.length === 1 && pageNumber > 1) {
        updateAddress(pageNumber - 1, active)
      } else {
        reload()
      }
    } catch (failure) {
      setPending(null)
      setActionError(errorMessage(failure))
    } finally {
      setBusy(false)
    }
  }

  return (
    <section aria-labelledby={titleId} className="page">
      <div className="page-header">
        <h1 id={titleId}>{title}</h1>
        <Link to={`${basePath}/new`} className="button-link">
          {newLabel}
        </Link>
      </div>

      <div className="filter-bar">
        <div className="form-field">
          <label htmlFor={`${titleId}-active`}>Show</label>
          <select
            id={`${titleId}-active`}
            value={active === undefined ? 'all' : String(active)}
            onChange={(event) => {
              const value = event.target.value
              updateAddress(1, value === 'all' ? undefined : value === 'true')
            }}
          >
            <option value="all">All</option>
            <option value="true">Active only</option>
            <option value="false">Retired only</option>
          </select>
        </div>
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

      {pending !== null && (
        <Modal
          labelledBy="delete-title"
          describedBy="delete-description"
          onDismiss={busy ? undefined : () => {
            setPending(null)
          }}
        >
          <h2 id="delete-title">Delete {noun.one}?</h2>
          <p id="delete-description">
            {describe(pending)} will be removed from the price list for good. This is only possible while no work
            order uses it; otherwise retire it instead.
          </p>
          <div className="dialog-actions">
            <button
              type="button"
              className="button-danger"
              disabled={busy}
              onClick={() => {
                void confirmDelete(pending)
              }}
            >
              {busy ? 'Deleting...' : 'Delete'}
            </button>
            <button
              type="button"
              autoFocus
              disabled={busy}
              onClick={() => {
                setPending(null)
              }}
            >
              Cancel
            </button>
          </div>
        </Modal>
      )}

      {loading && <p role="status">Loading {noun.many}...</p>}
      {error !== null && (
        <div role="alert" className="form-error">
          <p>{error}</p>
          <button type="button" onClick={reload}>
            Try again
          </button>
        </div>
      )}

      {page !== null && !loading && page.content.length === 0 && <p>No {noun.many} found.</p>}

      {page !== null && page.content.length > 0 && (
        <TableScroll>
          <table className="data-table" aria-labelledby={titleId}>
            <thead>
              <tr>
                {columns.map((column) => (
                  <th key={column.header} scope="col" className={column.numeric === true ? 'numeric' : undefined}>
                    {column.header}
                  </th>
                ))}
                <th scope="col">Status</th>
                <th scope="col">Actions</th>
              </tr>
            </thead>
            <tbody>
              {page.content.map((entry) => (
                <tr key={entry.id}>
                  {columns.map((column) => (
                    <td key={column.header} className={column.numeric === true ? 'numeric' : undefined}>
                      {column.cell(entry)}
                    </td>
                  ))}
                  <td>{entry.active ? 'Active' : 'Retired'}</td>
                  <td className="row-actions">
                    <Link to={`${basePath}/${String(entry.id)}/edit`} aria-label={`Edit ${describe(entry)}`}>
                      Edit
                    </Link>
                    <button
                      type="button"
                      aria-label={`${entry.active ? 'Retire' : 'Reactivate'} ${describe(entry)}`}
                      disabled={busy}
                      onClick={() => {
                        void toggleActive(entry)
                      }}
                    >
                      {entry.active ? 'Retire' : 'Reactivate'}
                    </button>
                    <button
                      type="button"
                      className="button-danger"
                      aria-label={`Delete ${describe(entry)}`}
                      disabled={busy}
                      onClick={() => {
                        setActionError(null)
                        setPending(entry)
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
        <Pagination
          pageNumber={pageNumber}
          page={page}
          loading={loading}
          noun={noun}
          onPage={(target) => {
            updateAddress(target, active)
          }}
        />
      )}
    </section>
  )
}
