import type { ReactNode } from 'react'
import { Link } from 'react-router'
import type { EntityState } from './useEntity'

interface LoadedEntityProps<T> {
  /** `null` when the address does not hold a valid id. */
  id: number | null
  state: EntityState<T>
  what: string
  back: { to: string; label: string }
  children: (value: T) => ReactNode
}

/** Renders "not found", loading or the load problem (each with a way back), or `children` once the entity is there. */
export function LoadedEntity<T>({ id, state, what, back, children }: LoadedEntityProps<T>) {
  if (id !== null && state.status === 'loaded') return children(state.value)
  let message
  if (id === null) {
    message = <p role="alert">The requested item was not found.</p>
  } else if (state.status === 'loading') {
    message = <p role="status">Loading {what}...</p>
  } else {
    message = (
      <p role="alert" className="form-error">
        {state.status === 'error' ? state.error : ''}
      </p>
    )
  }
  return (
    <>
      {message}
      <Link to={back.to}>{back.label}</Link>
    </>
  )
}
