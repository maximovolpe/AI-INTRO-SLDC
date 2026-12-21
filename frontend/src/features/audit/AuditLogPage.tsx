import { useCallback, useState, type SubmitEvent } from 'react'
import { Link, useSearchParams } from 'react-router'
import { Pagination } from '../../layout/Pagination'
import { TextField } from '../../layout/TextField'
import { usePagedList } from '../../layout/usePagedList'
import { AUDIT_ACTIONS, listAuditLog, type AuditAction, type AuditLogEntry } from './auditApi'
import {
  formFrom,
  hasAuditFilters,
  parseAuditParams,
  readAuditForm,
  toAuditApiFilter,
  toAuditParams,
  type AuditFilterErrors,
  type AuditFilterForm,
  type AuditFilterValues,
} from './auditLogParams'
import { TableScroll } from '../../layout/TableScroll'

export const AUDIT_PAGE_SIZE = 20

const ACTION_LABELS: Readonly<Record<AuditAction, string>> = {
  STATUS_CHANGE: 'Status change',
  STATUS_CANCEL: 'Cancellation',
  STATUS_ROLLBACK: 'Rollback',
  TOTAL_CHANGE: 'Total change',
  PAYMENT_RECORDED: 'Payment recorded',
  PAYMENT_UPDATED: 'Payment changed',
  PAYMENT_DELETED: 'Payment deleted',
}

function actionLabel(action: string): string {
  const known = AUDIT_ACTIONS.find((candidate) => candidate === action)
  return known === undefined ? action : ACTION_LABELS[known]
}

function EntityCell({ entry }: { entry: AuditLogEntry }) {
  const text = `${entry.entityType} #${String(entry.entityId)}`
  return entry.entityType === 'WORK_ORDER' ? <Link to={`/work-orders/${String(entry.entityId)}`}>{text}</Link> : <>{text}</>
}

interface AuditFiltersProps {
  applied: AuditFilterValues
  onApply: (filters: AuditFilterValues) => void
}

/** The filter form; it starts again from the address whenever the applied filters change (the page keys it). */
function AuditFilters({ applied, onApply }: AuditFiltersProps) {
  const [form, setForm] = useState<AuditFilterForm>(() => formFrom(applied))
  const [errors, setErrors] = useState<AuditFilterErrors>({})

  function set(field: keyof AuditFilterForm) {
    return (value: string) => {
      setForm((previous) => ({ ...previous, [field]: value }))
    }
  }

  function submit(event: SubmitEvent<HTMLFormElement>) {
    event.preventDefault()
    const result = readAuditForm(form)
    if ('errors' in result) {
      setErrors(result.errors)
      return
    }
    setErrors({})
    onApply(result.filters)
  }

  return (
    <form className="filter-bar" aria-label="Audit log filters" noValidate onSubmit={submit}>
      <TextField
        id="audit-entity-type"
        label="Entity type"
        value={form.entityType}
        onChange={set('entityType')}
        hint="For example WORK_ORDER."
        maxLength={50}
        error={errors.entityType}
      />
      <TextField
        id="audit-entity-id"
        label="Entity id"
        inputMode="numeric"
        value={form.entityId}
        onChange={set('entityId')}
        maxLength={16}
        error={errors.entityId}
      />
      <TextField
        id="audit-actor"
        label="Actor"
        value={form.actor}
        onChange={set('actor')}
        hint="Exact username."
        error={errors.actor}
      />
      {(['from', 'to'] as const).map((field) => {
        const id = `audit-${field}`
        const error = errors[field]
        return (
          <div className="form-field" key={field}>
            <label htmlFor={id}>{field === 'from' ? 'From' : 'To'}</label>
            <input
              id={id}
              type="date"
              value={form[field]}
              aria-invalid={error !== undefined}
              aria-describedby={error === undefined ? undefined : `${id}-error`}
              onChange={(event) => {
                set(field)(event.target.value)
              }}
            />
            {error !== undefined && (
              <p id={`${id}-error`} className="field-error">
                {error}
              </p>
            )}
          </div>
        )
      })}
      <div className="form-actions">
        <button type="submit">Apply filters</button>
        <button
          type="button"
          onClick={() => {
            onApply({ entityType: null, entityId: null, actor: null, from: null, to: null })
          }}
        >
          Clear filters
        </button>
      </div>
    </form>
  )
}

/**
 * `/audit-log` (ADMIN): the append-only audit log, newest first, server-paged, filterable by entity, actor and a day
 * range. Filters and page live in the address, so a link such as the one on an order page opens a filtered view.
 */
export function AuditLogPage() {
  const [searchParams, setSearchParams] = useSearchParams()
  const { filters, page: pageNumber } = parseAuditParams(searchParams)
  const filterKey = JSON.stringify(filters)
  const address = searchParams.toString()

  // Keyed on the address text, so a re-render with the same address does not start a new request.
  const loader = useCallback(
    (signal: AbortSignal) => {
      const state = parseAuditParams(new URLSearchParams(address))
      return listAuditLog(toAuditApiFilter(state.filters), { page: state.page - 1, size: AUDIT_PAGE_SIZE }, signal)
    },
    [address],
  )
  const { page, loading, error, reload } = usePagedList(loader, 'Loading the audit log failed. Please try again.')

  function go(nextFilters: AuditFilterValues, nextPage: number) {
    setSearchParams(toAuditParams({ filters: nextFilters, page: nextPage }))
  }

  const filtered = hasAuditFilters(filters)

  return (
    <section aria-labelledby="audit-title" className="page">
      <h1 id="audit-title">Audit log</h1>
      <p>Every status change, total change and payment change, with who made it and when. Entries are never changed.</p>
      <AuditFilters
        key={filterKey}
        applied={filters}
        onApply={(next) => {
          go(next, 1)
        }}
      />

      {loading && <p role="status">Loading audit entries...</p>}
      {error !== null && (
        <div role="alert" className="form-error">
          <p>{error}</p>
          <button type="button" onClick={reload}>
            Try again
          </button>
        </div>
      )}
      {page !== null && !loading && page.content.length === 0 && (
        <p>{filtered ? 'No audit entries match these filters.' : 'No audit entries yet.'}</p>
      )}
      {page !== null && page.content.length > 0 && (
        <TableScroll>
          <table className="data-table" aria-labelledby="audit-title">
            <thead>
              <tr>
                <th scope="col">Time</th>
                <th scope="col">Actor</th>
                <th scope="col">Entity</th>
                <th scope="col">Action</th>
                <th scope="col">Old value</th>
                <th scope="col">New value</th>
                <th scope="col">Reason</th>
              </tr>
            </thead>
            <tbody>
              {page.content.map((entry) => (
                <tr key={entry.id}>
                  <td>
                    <time dateTime={entry.occurredAt}>{new Date(entry.occurredAt).toLocaleString()}</time>
                  </td>
                  <td>{entry.actorUsername}</td>
                  <td>
                    <EntityCell entry={entry} />
                  </td>
                  <td>{actionLabel(entry.action)}</td>
                  <td>{entry.oldValue ?? '-'}</td>
                  <td>{entry.newValue ?? '-'}</td>
                  <td>{entry.reason ?? '-'}</td>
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
          noun={{ one: 'entry', many: 'entries' }}
          onPage={(target) => {
            go(filters, target)
          }}
        />
      )}
    </section>
  )
}
