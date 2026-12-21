import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { useState } from 'react'
import { describe, expect, it, vi } from 'vitest'
import { Modal } from './Modal'

function Harness({ onDismiss }: { onDismiss: (() => void) | undefined }) {
  const [open, setOpen] = useState(false)
  return (
    <>
      <button
        type="button"
        onClick={() => {
          setOpen(true)
        }}
      >
        Open
      </button>
      {open && (
        <Modal
          labelledBy="t"
          describedBy="d"
          onDismiss={
            onDismiss === undefined
              ? undefined
              : () => {
                  onDismiss()
                  setOpen(false)
                }
          }
        >
          <h2 id="t">Title</h2>
          <p id="d">Text</p>
          <button type="button">First</button>
          <button type="button">Last</button>
        </Modal>
      )}
    </>
  )
}

describe('Modal', () => {
  it('is a labelled modal alert dialog', async () => {
    render(<Harness onDismiss={vi.fn()} />)
    await userEvent.click(screen.getByRole('button', { name: 'Open' }))
    const dialog = screen.getByRole('alertdialog', { name: 'Title' })
    expect(dialog).toHaveAttribute('aria-modal', 'true')
    expect(dialog).toHaveAccessibleDescription('Text')
  })

  it('keeps Tab and Shift+Tab inside the dialog', async () => {
    const user = userEvent.setup()
    render(<Harness onDismiss={vi.fn()} />)
    await user.click(screen.getByRole('button', { name: 'Open' }))
    screen.getByRole('button', { name: 'First' }).focus()
    await user.tab({ shift: true })
    expect(screen.getByRole('button', { name: 'Last' })).toHaveFocus()
    await user.tab()
    expect(screen.getByRole('button', { name: 'First' })).toHaveFocus()
  })

  it('closes on Escape and returns focus to the opener', async () => {
    const user = userEvent.setup()
    const onDismiss = vi.fn()
    render(<Harness onDismiss={onDismiss} />)
    await user.click(screen.getByRole('button', { name: 'Open' }))
    screen.getByRole('button', { name: 'First' }).focus()
    await user.keyboard('{Escape}')
    expect(onDismiss).toHaveBeenCalledTimes(1)
    expect(screen.queryByRole('alertdialog')).not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Open' })).toHaveFocus()
  })

  it('ignores Escape while it cannot be dismissed', async () => {
    const user = userEvent.setup()
    render(<Harness onDismiss={undefined} />)
    await user.click(screen.getByRole('button', { name: 'Open' }))
    screen.getByRole('button', { name: 'First' }).focus()
    await user.keyboard('{Escape}')
    expect(screen.getByRole('alertdialog')).toBeInTheDocument()
  })
})
