import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { TableScroll } from './TableScroll'

describe('TableScroll', () => {
  it('keeps the table and its accessible name, and is reachable with the keyboard', async () => {
    render(
      <TableScroll>
        <table aria-label="Orders">
          <tbody>
            <tr>
              <td>Order 1</td>
            </tr>
          </tbody>
        </table>
      </TableScroll>,
    )

    expect(screen.getByRole('table', { name: 'Orders' })).toBeInTheDocument()
    await userEvent.tab()
    expect(screen.getByRole('table').parentElement).toHaveFocus()
  })

  it('adds no region or group of its own to the accessibility tree', () => {
    render(
      <TableScroll>
        <table aria-label="Orders" />
      </TableScroll>,
    )

    expect(screen.queryByRole('region')).not.toBeInTheDocument()
    expect(screen.queryByRole('group')).not.toBeInTheDocument()
  })
})
