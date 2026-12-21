import {
  DEFAULT_SORT,
  NO_FILTERS,
  parseDay,
  parseListParams,
  rangeError,
  toApiFilter,
  toListParams,
} from './workOrderListParams'

describe('workOrderListParams', () => {
  it('reads every value of the address and writes it back unchanged', () => {
    const query = 'status=PAID&from=2026-01-31&to=2026-02-28&mechanicId=12&vehicleId=40&page=3&sort=status%2Casc'
    const state = parseListParams(new URLSearchParams(query))

    expect(state).toEqual({
      filters: { status: 'PAID', from: '2026-01-31', to: '2026-02-28', mechanicId: 12, vehicleId: 40 },
      page: 3,
      sort: { field: 'status', direction: 'asc' },
    })
    expect(new URLSearchParams(toListParams(state)).toString()).toBe(query)
  })

  it('leaves the defaults out of the address', () => {
    expect(toListParams({ filters: NO_FILTERS, page: 1, sort: DEFAULT_SORT })).toEqual({})
  })

  it.each([
    ['2026-02-29', null],
    ['2028-02-29', '2028-02-29'],
    ['2026-13-01', null],
    ['2026-1-01', null],
    ['', null],
  ])('reads the day %j as %j', (raw, expected) => {
    expect(parseDay(raw)).toBe(expected)
  })

  it.each(['total', 'total,up', 'total,asc,id', 'complaint,asc', ',desc'])('falls back to newest first for sort=%s', (sort) => {
    expect(parseListParams(new URLSearchParams({ sort })).sort).toEqual(DEFAULT_SORT)
  })

  it.each(['0', '-1', '1.5', '1e3', '99999999999999999999', 'abc'])('ignores the id %s', (raw) => {
    expect(parseListParams(new URLSearchParams({ mechanicId: raw, vehicleId: raw })).filters).toEqual(NO_FILTERS)
  })

  it('accepts a range of one day and refuses an inverted one', () => {
    expect(rangeError({ from: '2026-12-01', to: '2026-12-01' })).toBeNull()
    expect(rangeError({ from: '2026-12-01', to: null })).toBeNull()
    expect(rangeError({ from: '2026-12-02', to: '2026-12-01' })).toBe('The From date must be on or before the To date.')
  })

  it('turns the days into inclusive instants of the local day', () => {
    const filter = toApiFilter({ ...NO_FILTERS, from: '2026-12-01', to: '2026-12-05' })

    expect(filter.from).toBe(new Date(2026, 11, 1, 0, 0, 0, 0).toISOString())
    expect(filter.to).toBe(new Date(2026, 11, 5, 23, 59, 59, 999).toISOString())
    expect(new Date(filter.to ?? '').getTime() - new Date(filter.from ?? '').getTime()).toBeGreaterThan(4 * 86_400_000)
    expect(toApiFilter(NO_FILTERS)).toEqual({
      status: undefined,
      from: undefined,
      to: undefined,
      mechanicId: undefined,
      vehicleId: undefined,
    })
  })
})
