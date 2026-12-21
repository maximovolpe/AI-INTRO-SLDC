import { AccountPanel } from '../accounts/AccountPanel'
import { createCustomerAccount, setCustomerAccountEnabled, type Customer } from './customersApi'

/**
 * The customer's login on the customer card: create one, then enable or disable it. A deleted customer cannot get a
 * login or have it enabled again (the server answers 409 as well); disabling stays possible.
 */
export function CustomerAccountPanel({ customer }: { customer: Customer }) {
  return (
    <AccountPanel
      idPrefix={`customer-${String(customer.id)}`}
      account={customer.account}
      blockedReason={customer.deleted ? 'A deleted customer cannot sign in.' : null}
      onCreate={(request) => createCustomerAccount(customer.id, request)}
      onSetEnabled={(enabled) => setCustomerAccountEnabled(customer.id, enabled)}
    />
  )
}
