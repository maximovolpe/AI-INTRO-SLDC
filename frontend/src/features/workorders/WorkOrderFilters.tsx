import { useEffect, useState, type SubmitEvent } from 'react'
import { ApiError } from '../../api/errors'
import { WORK_ORDER_STATUSES, type WorkOrderStatus } from '../../api/types'
import { getVehicle } from '../vehicles/vehiclesApi'
import { STATUS_LABELS } from './statusLabels'
import { rangeError, type WorkOrderFilterValues } from './workOrderListParams'
import { findVehicles, listMechanics, type MechanicOption, type VehicleCandidate } from './workOrdersApi'

/** A vehicle as the filter names it. */
interface VehicleChoice {
  id: number
  label: string
}

function vehicleLabel(vehicle: { make: string; model: string; licensePlate: string }): string {
  return `${vehicle.make} ${vehicle.model}, ${vehicle.licensePlate}`
}

function messageOf(error: unknown, fallback: string): string {
  return error instanceof ApiError ? error.message : fallback
}

type MechanicsResult = { mechanics: MechanicOption[] } | { error: string }

type SearchState =
  | { kind: 'idle' }
  | { kind: 'searching' }
  | { kind: 'found'; candidates: VehicleCandidate[]; total: number }
  | { kind: 'error'; message: string }

interface WorkOrderFiltersProps {
  /** The filters the table shows now (from the address). */
  applied: WorkOrderFilterValues
  /** Called only with a valid combination; the page puts it into the address. */
  onApply: (filters: WorkOrderFilterValues) => void
  onClear: () => void
}

/**
 * The filter bar of the work order table: status, intake date range, mechanic and vehicle. Changes take effect on
 * "Apply filters", so the table does not reload on every keystroke; a From day after the To day is refused here.
 */
export function WorkOrderFilters({ applied, onApply, onClear }: WorkOrderFiltersProps) {
  const [mechanics, setMechanics] = useState<MechanicsResult | null>(null)
  // The name of a vehicle chosen in the search, so applying it does not need another request for its label.
  const [knownVehicle, setKnownVehicle] = useState<VehicleChoice | null>(null)
  const [resetCount, setResetCount] = useState(0)

  useEffect(() => {
    const controller = new AbortController()
    listMechanics(controller.signal).then(
      (page) => {
        setMechanics({ mechanics: page.content })
      },
      (error: unknown) => {
        if (controller.signal.aborted) return
        setMechanics({ error: messageOf(error, 'The mechanics could not be loaded.') })
      },
    )
    return () => {
      controller.abort()
    }
  }, [])

  // A vehicle filter that came with the address (reload, shared link) is named from the vehicle itself.
  const appliedVehicleId = applied.vehicleId
  const labelKnown = appliedVehicleId === null || knownVehicle?.id === appliedVehicleId
  useEffect(() => {
    if (labelKnown) return
    const controller = new AbortController()
    getVehicle(appliedVehicleId, controller.signal).then(
      (vehicle) => {
        setKnownVehicle({ id: vehicle.id, label: vehicleLabel(vehicle) })
      },
      () => {
        if (controller.signal.aborted) return
        setKnownVehicle({ id: appliedVehicleId, label: `Vehicle #${String(appliedVehicleId)}` })
      },
    )
    return () => {
      controller.abort()
    }
  }, [appliedVehicleId, labelKnown])

  const appliedVehicle: VehicleChoice | null =
    appliedVehicleId === null
      ? null
      : {
          id: appliedVehicleId,
          label: labelKnown && knownVehicle !== null ? knownVehicle.label : `Vehicle #${String(appliedVehicleId)}`,
        }

  return (
    <FilterForm
      // A new address (apply, clear, back button) starts the form again from what the table shows.
      key={`${JSON.stringify(applied)}:${String(resetCount)}`}
      applied={applied}
      appliedVehicle={appliedVehicle}
      mechanics={mechanics}
      onApply={(filters, vehicle) => {
        if (vehicle !== null) setKnownVehicle(vehicle)
        onApply(filters)
      }}
      onClear={() => {
        setResetCount((count) => count + 1)
        onClear()
      }}
    />
  )
}

interface FilterFormProps {
  applied: WorkOrderFilterValues
  appliedVehicle: VehicleChoice | null
  mechanics: MechanicsResult | null
  onApply: (filters: WorkOrderFilterValues, vehicle: VehicleChoice | null) => void
  onClear: () => void
}

function FilterForm({ applied, appliedVehicle, mechanics, onApply, onClear }: FilterFormProps) {
  const [status, setStatus] = useState<WorkOrderStatus | ''>(applied.status ?? '')
  const [from, setFrom] = useState(applied.from ?? '')
  const [to, setTo] = useState(applied.to ?? '')
  const [mechanicId, setMechanicId] = useState(applied.mechanicId === null ? '' : String(applied.mechanicId))
  // `undefined`: unchanged, so the applied vehicle (whose name may still be loading) is shown.
  const [chosenVehicle, setChosenVehicle] = useState<VehicleChoice | null | undefined>(undefined)
  const [error, setError] = useState<string | null>(null)
  const vehicle = chosenVehicle === undefined ? appliedVehicle : chosenVehicle

  function submit(event: SubmitEvent<HTMLFormElement>) {
    event.preventDefault()
    const filters: WorkOrderFilterValues = {
      status: status === '' ? null : status,
      from: from === '' ? null : from,
      to: to === '' ? null : to,
      mechanicId: mechanicId === '' ? null : Number(mechanicId),
      vehicleId: vehicle?.id ?? null,
    }
    const problem = rangeError(filters)
    setError(problem)
    if (problem !== null) return
    onApply(filters, chosenVehicle ?? null)
  }

  const mechanicList = mechanics !== null && 'mechanics' in mechanics ? mechanics.mechanics : []
  const selectedMechanicMissing = mechanicId !== '' && !mechanicList.some((mechanic) => String(mechanic.id) === mechanicId)

  return (
    <form className="filter-bar" aria-label="Work order filters" noValidate onSubmit={submit}>
      <div className="form-field">
        <label htmlFor="wo-filter-status">Status</label>
        <select
          id="wo-filter-status"
          value={status}
          onChange={(event) => {
            const value = event.target.value
            setStatus(WORK_ORDER_STATUSES.find((candidate) => candidate === value) ?? '')
          }}
        >
          <option value="">Any status</option>
          {WORK_ORDER_STATUSES.map((candidate) => (
            <option key={candidate} value={candidate}>
              {STATUS_LABELS[candidate]}
            </option>
          ))}
        </select>
      </div>

      <div className="form-field">
        <label htmlFor="wo-filter-from">From</label>
        <input
          id="wo-filter-from"
          type="date"
          value={from}
          max={to === '' ? undefined : to}
          aria-invalid={error !== null}
          aria-describedby={error !== null ? 'wo-filter-range-error' : undefined}
          onChange={(event) => {
            setFrom(event.target.value)
          }}
        />
      </div>

      <div className="form-field">
        <label htmlFor="wo-filter-to">To</label>
        <input
          id="wo-filter-to"
          type="date"
          value={to}
          min={from === '' ? undefined : from}
          aria-invalid={error !== null}
          aria-describedby={error !== null ? 'wo-filter-range-error' : undefined}
          onChange={(event) => {
            setTo(event.target.value)
          }}
        />
      </div>

      <div className="form-field">
        <label htmlFor="wo-filter-mechanic">Mechanic</label>
        <select
          id="wo-filter-mechanic"
          value={mechanicId}
          onChange={(event) => {
            setMechanicId(event.target.value)
          }}
        >
          <option value="">Any mechanic</option>
          {selectedMechanicMissing && <option value={mechanicId}>Mechanic #{mechanicId}</option>}
          {mechanicList.map((mechanic) => (
            <option key={mechanic.id} value={String(mechanic.id)}>
              {mechanic.fullName}
              {mechanic.active ? '' : ' (inactive)'}
            </option>
          ))}
        </select>
        {mechanics === null && <span className="field-hint">Loading mechanics...</span>}
        {mechanics !== null && 'error' in mechanics && (
          <span role="alert" className="field-error">
            {mechanics.error}
          </span>
        )}
      </div>

      <VehicleFilter
        vehicle={vehicle}
        onChange={(choice) => {
          setChosenVehicle(choice)
        }}
      />

      {error !== null && (
        <p id="wo-filter-range-error" role="alert" className="field-error filter-error">
          {error}
        </p>
      )}

      <div className="form-actions filter-actions">
        <button type="submit">Apply filters</button>
        <button type="button" onClick={onClear}>
          Clear filters
        </button>
      </div>
    </form>
  )
}

interface VehicleFilterProps {
  vehicle: VehicleChoice | null
  onChange: (vehicle: VehicleChoice | null) => void
}

/** Chooses one vehicle by plate or VIN through the search endpoint, so no list of every vehicle is needed. */
function VehicleFilter({ vehicle, onChange }: VehicleFilterProps) {
  const [text, setText] = useState('')
  const [search, setSearch] = useState<SearchState>({ kind: 'idle' })

  async function runSearch() {
    const query = text.trim()
    if (query.length < 2) {
      setSearch({ kind: 'error', message: 'Enter at least 2 characters of a plate or VIN.' })
      return
    }
    setSearch({ kind: 'searching' })
    try {
      const page = await findVehicles(query)
      setSearch({ kind: 'found', candidates: page.content, total: page.totalElements })
    } catch (failure) {
      setSearch({ kind: 'error', message: messageOf(failure, 'Searching failed. Please try again.') })
    }
  }

  return (
    <fieldset className="vehicle-filter">
      <legend>Vehicle</legend>
      <p>
        {vehicle === null ? 'Any vehicle' : `Vehicle: ${vehicle.label}`}{' '}
        {vehicle !== null && (
          <button
            type="button"
            onClick={() => {
              onChange(null)
            }}
          >
            Clear vehicle
          </button>
        )}
      </p>
      <div className="owner-search">
        <label htmlFor="wo-filter-vehicle-search">Find vehicle</label>
        <input
          id="wo-filter-vehicle-search"
          type="search"
          placeholder="Plate or VIN"
          value={text}
          maxLength={100}
          onChange={(event) => {
            setText(event.target.value)
          }}
          onKeyDown={(event) => {
            // Enter searches instead of applying the filters.
            if (event.key === 'Enter') {
              event.preventDefault()
              void runSearch()
            }
          }}
        />
        <button
          type="button"
          disabled={search.kind === 'searching'}
          onClick={() => {
            void runSearch()
          }}
        >
          Search
        </button>
      </div>
      {search.kind === 'searching' && <p role="status">Searching...</p>}
      {search.kind === 'error' && (
        <p role="alert" className="form-error">
          {search.message}
        </p>
      )}
      {search.kind === 'found' && search.candidates.length === 0 && <p>No vehicles found.</p>}
      {search.kind === 'found' && search.candidates.length > 0 && (
        <>
          <ul className="owner-candidates" aria-label="Matching vehicles">
            {search.candidates.map((candidate) => {
              const label = vehicleLabel(candidate)
              return (
                <li key={candidate.id}>
                  <span>
                    {label} ({candidate.ownerName})
                  </span>{' '}
                  <button
                    type="button"
                    aria-label={`Choose ${label}`}
                    onClick={() => {
                      onChange({ id: candidate.id, label })
                      setSearch({ kind: 'idle' })
                      setText('')
                    }}
                  >
                    Choose
                  </button>
                </li>
              )
            })}
          </ul>
          {search.total > search.candidates.length && (
            <p>
              Showing {search.candidates.length} of {search.total} vehicles; type more to narrow the search.
            </p>
          )}
        </>
      )}
    </fieldset>
  )
}
