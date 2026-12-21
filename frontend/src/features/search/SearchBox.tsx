import { useEffect, useRef, useState, type ChangeEvent, type SubmitEvent } from 'react'
import { useLocation, useNavigate, useSearchParams } from 'react-router'
import { isSearchable, SEARCH_MAX_LENGTH, SEARCH_MIN_LENGTH } from './searchApi'
import { SEARCH_DEBOUNCE_MS, SEARCH_PATH, searchPath } from './searchParams'

/**
 * Header search over customers and vehicles (ADMIN only; the shell decides whether to render it). Typing opens the
 * results page once the text has paused for `SEARCH_DEBOUNCE_MS`, so a burst of keystrokes costs one request; Enter
 * searches at once. Texts the server would refuse (fewer than 2 characters after trimming) never leave the browser.
 */
export function SearchBox() {
  const navigate = useNavigate()
  const location = useLocation()
  const [params] = useSearchParams()
  const [text, setText] = useState(() => (location.pathname === SEARCH_PATH ? (params.get('q') ?? '') : ''))
  const timer = useRef<number | null>(null)

  useEffect(
    () => () => {
      if (timer.current !== null) window.clearTimeout(timer.current)
    },
    [],
  )

  function cancelPending() {
    if (timer.current !== null) {
      window.clearTimeout(timer.current)
      timer.current = null
    }
  }

  // While the results page is open, follow-up searches replace its history entry instead of piling up one per pause.
  const onResults = location.pathname === SEARCH_PATH

  function onChange(event: ChangeEvent<HTMLInputElement>) {
    const value = event.target.value
    setText(value)
    cancelPending()
    if (!isSearchable(value)) return
    timer.current = window.setTimeout(() => {
      timer.current = null
      void navigate(searchPath(value), { replace: onResults })
    }, SEARCH_DEBOUNCE_MS)
  }

  function onSubmit(event: SubmitEvent<HTMLFormElement>) {
    event.preventDefault()
    cancelPending()
    if (isSearchable(text)) void navigate(searchPath(text))
  }

  const tooShort = text.trim().length > 0 && text.trim().length < SEARCH_MIN_LENGTH

  return (
    <form role="search" aria-label="Customers and vehicles" className="search-box" onSubmit={onSubmit}>
      <input
        type="search"
        aria-label="Search customers and vehicles"
        aria-describedby={tooShort ? 'search-box-hint' : undefined}
        placeholder="Name, phone, plate or VIN"
        maxLength={SEARCH_MAX_LENGTH}
        value={text}
        onChange={onChange}
      />
      {tooShort && (
        <span id="search-box-hint" className="search-box-hint">
          Type at least {SEARCH_MIN_LENGTH} characters.
        </span>
      )}
    </form>
  )
}
