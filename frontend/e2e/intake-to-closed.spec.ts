import { expect, test, type Browser, type Page } from '@playwright/test'

/*
 * AC-8: the whole intake-to-closed flow through the browser, against the real backend and database. The only account
 * that has to exist is the bootstrap administrator of the dev profile; mechanics, the price list, customers, vehicles
 * and customer logins are created through the UI. Every name carries a per-test suffix, so the scenarios can run again
 * on a database that already holds data from earlier runs.
 */

const ADMIN_USERNAME = process.env.E2E_ADMIN_USERNAME ?? 'admin'
const ADMIN_PASSWORD = process.env.E2E_ADMIN_PASSWORD ?? 'dev-admin-password'
const PASSWORD = 'e2e-secret-pass'

/** Letters only: a search text containing a digit is matched against phone numbers, not names. */
function suffix(): string {
  let text = ''
  for (let index = 0; index < 6; index += 1) text += String.fromCharCode(97 + Math.floor(Math.random() * 26))
  return text
}

function digits(count: number): string {
  let text = ''
  for (let index = 0; index < count; index += 1) text += String(Math.floor(Math.random() * 10))
  return text
}

/** The last numeric segment of the current address, e.g. 12 for /customers/12. */
function idFromUrl(page: Page): string {
  const id = new URL(page.url()).pathname.split('/').filter((part) => /^\d+$/.test(part)).pop()
  if (id === undefined) throw new Error(`No id in ${page.url()}`)
  return id
}

async function signIn(page: Page, username: string, password: string) {
  await page.goto('/login')
  await page.getByLabel('Username', { exact: true }).fill(username)
  await page.getByLabel('Password', { exact: true }).fill(password)
  await page.getByRole('button', { name: 'Sign in' }).click()
  await expect(page.getByRole('button', { name: 'Sign out' })).toBeVisible()
}

/** A page in its own browser context: the session lives in sessionStorage, so each role needs its own tab. */
async function signedInPage(browser: Browser, username: string, password: string): Promise<Page> {
  const context = await browser.newContext()
  const page = await context.newPage()
  await signIn(page, username, password)
  return page
}

interface Mechanic {
  fullName: string
  username: string
}

async function createMechanic(page: Page, id: string, withLogin: boolean): Promise<Mechanic> {
  const mechanic = { fullName: `Mia Mechanic ${id}`, username: `mia.${id}` }
  await page.goto('/employees/new')
  await page.getByLabel('Full name', { exact: true }).fill(mechanic.fullName)
  await expect(page.getByLabel('Role', { exact: true })).toHaveValue('MECHANIC')
  await page.getByLabel('Hourly rate', { exact: true }).fill('35.00')
  if (withLogin) {
    await page.getByLabel('Username', { exact: true }).fill(mechanic.username)
    await page.getByLabel('Password', { exact: true }).fill(PASSWORD)
  } else {
    await page.getByLabel('Create a login now', { exact: true }).uncheck()
  }
  await page.getByRole('button', { name: 'Create employee' }).click()
  await expect(page.getByText(`Employee ${mechanic.fullName} was created`)).toBeVisible()
  return mechanic
}

interface CatalogItem {
  code: string
  name: string
  /** The option text of the line item pickers. */
  option: string
}

async function createService(page: Page, id: string): Promise<CatalogItem> {
  const code = `BRK-${id}`.toUpperCase()
  const name = `Brake service ${id}`
  await page.goto('/services/new')
  await page.getByLabel('Code', { exact: true }).fill(code)
  await page.getByLabel('Name', { exact: true }).fill(name)
  await page.getByLabel('Price per job', { exact: true }).fill('80.00')
  await page.getByLabel(/^Standard hours/).fill('1.5')
  await page.getByRole('button', { name: 'Create service' }).click()
  await expect(page.getByText(`Service ${code} was created.`)).toBeVisible()
  return { code, name, option: `${code} ${name}: 80.00 per job` }
}

async function createPart(page: Page, id: string): Promise<CatalogItem> {
  const code = `PAD-${id}`.toUpperCase()
  const name = `Brake fluid ${id}`
  await page.goto('/parts/new')
  await page.getByLabel('SKU', { exact: true }).fill(code)
  await page.getByLabel('Name', { exact: true }).fill(name)
  await page.getByLabel('Purchase price', { exact: true }).fill('7.10')
  await page.getByLabel('Sale price', { exact: true }).fill('12.40')
  await page.getByRole('button', { name: 'Create part' }).click()
  await expect(page.getByText(`Part ${code} was created.`)).toBeVisible()
  return { code, name, option: `${code} ${name}: 12.40` }
}

interface Customer {
  id: string
  fullName: string
}

/** Creates the customer and opens their card through the global search. */
async function createCustomer(page: Page, fullName: string): Promise<Customer> {
  await page.goto('/customers/new')
  await page.getByLabel('Full name', { exact: true }).fill(fullName)
  await page.getByLabel('Phone', { exact: true }).fill(`+3725${digits(7)}`)
  await page.getByRole('button', { name: 'Create customer' }).click()
  await expect(page.getByText(`Customer ${fullName} was created.`)).toBeVisible()

  await page.getByLabel('Search customers and vehicles', { exact: true }).fill(fullName)
  await page.getByLabel('Search customers and vehicles', { exact: true }).press('Enter')
  await expect(page.getByRole('heading', { level: 1, name: `Search results for "${fullName}"` })).toBeVisible()
  await page.getByRole('table', { name: /^Customers \(/ }).getByRole('link', { name: fullName, exact: true }).click()
  await expect(page.getByRole('heading', { level: 1, name: fullName })).toBeVisible()
  return { id: idFromUrl(page), fullName }
}

async function createCustomerLogin(page: Page, customer: Customer, username: string) {
  await page.goto(`/customers/${customer.id}`)
  const panel = page.getByRole('region', { name: 'Login' })
  await panel.getByLabel('Username', { exact: true }).fill(username)
  await panel.getByLabel('Password', { exact: true }).fill(PASSWORD)
  await panel.getByRole('button', { name: 'Create login' }).click()
  await expect(page.getByText(`Login ${username} was created.`)).toBeVisible()
}

interface Vehicle {
  id: string
  plate: string
}

/** Adds a vehicle from the customer card ("Add vehicle" presets the owner). */
async function createVehicle(page: Page, customer: Customer, id: string): Promise<Vehicle> {
  const plate = `E2E-${id}`.toUpperCase()
  await page.goto(`/customers/${customer.id}`)
  await page.getByRole('link', { name: 'Add vehicle' }).click()
  await expect(page.getByText(`Owner: ${customer.fullName}`)).toBeVisible()
  await page.getByLabel('Make', { exact: true }).fill('Skoda')
  await page.getByLabel('Model', { exact: true }).fill('Octavia')
  await page.getByLabel(/^Model year/).fill('2019')
  // Digits only: a VIN never contains I, O or Q.
  await page.getByLabel('VIN', { exact: true }).fill(`TMB${digits(14)}`)
  await page.getByLabel('License plate', { exact: true }).fill(plate)
  await page.getByLabel(/^Mileage/).fill('84210')
  await page.getByRole('button', { name: 'Create vehicle' }).click()
  await expect(page.getByText('Vehicle Skoda Octavia was created.')).toBeVisible()
  return { id: idFromUrl(page), plate }
}

/** Creates an Appointment and returns its id; the order page is open afterwards. */
async function createOrder(page: Page, customer: Customer, vehicle: Vehicle, mechanic: Mechanic | null): Promise<string> {
  await page.goto('/work-orders/new')
  await page.getByLabel('Find customer', { exact: true }).fill(customer.fullName)
  await page.getByRole('button', { name: 'Search', exact: true }).click()
  await page.getByRole('button', { name: `Choose ${customer.fullName}` }).click()
  await page.getByLabel('Vehicle', { exact: true }).selectOption({ label: `Skoda Octavia (2019), ${vehicle.plate}` })
  await page.getByLabel('Complaint', { exact: true }).fill('Brakes squeak when stopping')
  if (mechanic !== null) await page.getByLabel('Mechanic', { exact: true }).selectOption({ label: mechanic.fullName })
  await page.getByRole('button', { name: 'Create work order' }).click()
  await expect(page.getByText(/Work order #\d+ was created\./)).toBeVisible()
  await expect(page.locator('.status-badge').first()).toHaveText('Appointment')
  return idFromUrl(page)
}

async function move(page: Page, button: string, newStatus: string) {
  await page.getByRole('region', { name: 'Status actions' }).getByRole('button', { name: button }).click()
  await expect(page.getByText(`The status is now ${newStatus}.`)).toBeVisible()
}

/** A move that needs a reason: a blank reason is refused on the client, then the reason is stored. */
async function moveWithReason(page: Page, button: string, newStatus: string, reason: string) {
  await page.getByRole('region', { name: 'Status actions' }).getByRole('button', { name: button }).click()
  const dialog = page.getByRole('alertdialog', { name: `${button}?` })
  await dialog.getByRole('button', { name: button }).click()
  await expect(dialog.getByText('Enter a reason; it is stored in the audit log.')).toBeVisible()
  await dialog.getByLabel('Reason', { exact: true }).fill(reason)
  await dialog.getByRole('button', { name: button }).click()
  await expect(page.getByText(`The status is now ${newStatus}.`)).toBeVisible()
}

/** Adds one job of the service and 1.5 of the part: 80.00 + 18.60 = 98.60. */
async function addServiceAndPart(page: Page, service: CatalogItem, part: CatalogItem) {
  await page.getByLabel('Service', { exact: true }).selectOption({ label: service.option })
  await page.getByRole('button', { name: 'Add service' }).click()
  await page.getByLabel('Part', { exact: true }).selectOption({ label: part.option })
  await page.getByRole('button', { name: 'Add part' }).click()
  await page.getByLabel(`Quantity of ${part.name}`, { exact: true }).fill('1.5')
  await expect(page.getByRole('status', { name: 'Total preview' })).toHaveText('98.60')
  await page.getByRole('button', { name: 'Save changes' }).click()
  // The server total replaces the preview once saved (the notice differs between the admin and the mechanic page).
  await expect(page.getByRole('status', { name: 'Total', exact: true })).toHaveText('98.60')
  await expect(page.getByRole('status', { name: 'Total preview' })).toHaveCount(0)
}

async function recordPayment(page: Page, amount: string, notice: string) {
  const payments = page.getByRole('region', { name: 'Payments' })
  await payments.getByLabel('Amount', { exact: true }).fill(amount)
  await payments.getByRole('button', { name: 'Record payment' }).click()
  await expect(page.getByText(notice)).toBeVisible()
}

/** Opens the audit log filtered on the order and returns the table. */
async function openOrderAudit(page: Page, orderId: string) {
  await page.goto(`/work-orders/${orderId}`)
  await page.getByRole('link', { name: 'Audit log of this order' }).click()
  const table = page.getByRole('table', { name: 'Audit log' })
  await expect(table).toBeVisible()
  return table
}

test('scenario 1: intake to Closed as admin, mechanic work, payments, audit and the customer view', async ({
  page,
  browser,
}) => {
  const id = suffix()
  await signIn(page, ADMIN_USERNAME, ADMIN_PASSWORD)

  // Admin sets up staff and the price list through the UI.
  const mechanic = await createMechanic(page, id, true)
  const service = await createService(page, id)
  const part = await createPart(page, id)

  // Intake: customer, vehicle, order with complaint and mechanic, opened.
  const customer = await createCustomer(page, `Ann Intake ${id}`)
  const vehicle = await createVehicle(page, customer, id)
  const orderId = await createOrder(page, customer, vehicle, mechanic)
  await move(page, 'Move to Work order', 'Work order')

  // Another customer's order, which the first customer must never see.
  const other = await createCustomer(page, `Otto Other ${id}`)
  const otherVehicle = await createVehicle(page, other, `${id}x`)
  const otherOrderId = await createOrder(page, other, otherVehicle, null)

  // Repair: the mechanic starts, records the work, pauses, resumes and finishes.
  const workshop = await signedInPage(browser, mechanic.username, PASSWORD)
  await expect(workshop.getByRole('heading', { name: 'My work orders' })).toBeVisible()
  await workshop.getByRole('link', { name: `Order #${orderId}` }).click()
  await expect(workshop.getByRole('link', { name: `Order #${otherOrderId}` })).toHaveCount(0)
  await move(workshop, 'Move to In progress', 'In progress')
  await expect(workshop.getByLabel(/^Unit price of/)).toHaveCount(0)
  await addServiceAndPart(workshop, service, part)
  await workshop.getByRole('textbox', { name: 'Notes' }).fill('Front pads worn to 2 mm')
  await workshop.getByRole('button', { name: 'Save notes' }).click()
  await expect(workshop.getByText('The notes were saved.')).toBeVisible()
  await move(workshop, 'Put on hold', 'On hold')
  await move(workshop, 'Resume work', 'In progress')
  await move(workshop, 'Move to Ready', 'Ready')
  await expect(workshop.getByRole('region', { name: 'Payments' })).toHaveCount(0)
  await workshop.context().close()

  // Settlement: payments down to zero, then Paid and Closed.
  await page.goto(`/work-orders/${orderId}`)
  await expect(page.locator('.status-badge').first()).toHaveText('Ready')
  const paid = page.getByRole('region', { name: 'Status actions' }).getByRole('button', { name: 'Move to Paid' })
  await expect(paid).toBeDisabled()
  await recordPayment(page, '50.00', 'A payment of 50.00 was recorded. Remaining balance: 48.60')
  await recordPayment(page, '48.60', 'A payment of 48.60 was recorded. Nothing is outstanding.')
  await move(page, 'Move to Paid', 'Paid')
  await move(page, 'Move to Closed', 'Closed')
  await expect(page.getByText('No status changes are possible from Closed.')).toBeVisible()

  // Audit: every status change, both total changes and both payments.
  const audit = await openOrderAudit(page, orderId)
  await expect(audit.getByRole('row').filter({ hasText: 'Status change' })).toHaveCount(7)
  await expect(audit.getByRole('row').filter({ hasText: 'Total change' })).toHaveCount(2)
  await expect(audit.getByRole('row').filter({ hasText: 'Payment recorded' })).toHaveCount(2)
  await expect(audit.getByRole('row').filter({ hasText: 'Status change' }).filter({ hasText: mechanic.username })).toHaveCount(
    4,
  )
  await expect(audit.getByRole('row').filter({ hasText: 'CLOSED' })).toHaveCount(1)

  // The customer gets a login and sees only their own order, read-only and without the notes.
  const customerUsername = `ann.${id}`
  await createCustomerLogin(page, customer, customerUsername)
  const portal = await signedInPage(browser, customerUsername, PASSWORD)
  const myOrders = portal.getByRole('table', { name: 'My orders' })
  await expect(myOrders.getByRole('link')).toHaveCount(1)
  await expect(myOrders.getByRole('link', { name: `Order #${orderId}` })).toBeVisible()
  await myOrders.getByRole('link', { name: `Order #${orderId}` }).click()
  await expect(portal.getByText('Total: 98.60')).toBeVisible()
  await expect(portal.getByText('Nothing is outstanding.')).toBeVisible()
  await expect(portal.getByRole('table', { name: 'Payments' }).getByRole('row')).toHaveCount(3)
  await expect(portal.getByText('Front pads worn')).toHaveCount(0)
  await expect(portal.getByRole('region', { name: 'Status actions' })).toHaveCount(0)
  await portal.goto(`/portal/orders/${otherOrderId}`)
  await expect(portal.getByText('You are not allowed to perform this operation.')).toBeVisible()
  await portal.context().close()
})

test('scenario 2: cancel with a reason, and cancel blocked while a payment exists', async ({ page }) => {
  const id = suffix()
  await signIn(page, ADMIN_USERNAME, ADMIN_PASSWORD)
  const customer = await createCustomer(page, `Cora Cancel ${id}`)
  const vehicle = await createVehicle(page, customer, id)

  const appointmentId = await createOrder(page, customer, vehicle, null)
  await moveWithReason(page, 'Cancel work order', 'Cancelled', 'Customer withdrew the booking')
  await expect(page.getByText('No status changes are possible from Cancelled.')).toBeVisible()
  const audit = await openOrderAudit(page, appointmentId)
  await expect(
    audit.getByRole('row').filter({ hasText: 'Cancellation' }).filter({ hasText: 'Customer withdrew the booking' }),
  ).toHaveCount(1)

  // A paid-in-part order rolled back to Work order cannot be cancelled while the payment is recorded.
  const mechanic = await createMechanic(page, id, false)
  const service = await createService(page, id)
  const part = await createPart(page, id)
  const orderId = await createOrder(page, customer, vehicle, mechanic)
  await move(page, 'Move to Work order', 'Work order')
  await move(page, 'Move to In progress', 'In progress')
  await addServiceAndPart(page, service, part)
  await move(page, 'Move to Ready', 'Ready')
  await recordPayment(page, '20.00', 'A payment of 20.00 was recorded. Remaining balance: 78.60')
  await moveWithReason(page, 'Roll back to In progress', 'In progress', 'Customer wants an extra check')
  await moveWithReason(page, 'Roll back to Work order', 'Work order', 'Diagnosis has to be repeated')
  const cancel = page.getByRole('region', { name: 'Status actions' }).getByRole('button', { name: 'Cancel work order' })
  await expect(cancel).toBeDisabled()
  await expect(cancel).toHaveAccessibleDescription('A work order with recorded payments cannot be cancelled')
  await page.goto(`/work-orders/${orderId}`)
  await expect(page.locator('.status-badge').first()).toHaveText('Work order')
})

test('scenario 3: rollback with a reason', async ({ page }) => {
  const id = suffix()
  await signIn(page, ADMIN_USERNAME, ADMIN_PASSWORD)
  const mechanic = await createMechanic(page, id, false)
  const service = await createService(page, id)
  const part = await createPart(page, id)
  const customer = await createCustomer(page, `Rob Rollback ${id}`)
  const vehicle = await createVehicle(page, customer, id)
  const orderId = await createOrder(page, customer, vehicle, mechanic)
  await move(page, 'Move to Work order', 'Work order')
  await move(page, 'Move to In progress', 'In progress')
  await addServiceAndPart(page, service, part)
  await move(page, 'Move to Ready', 'Ready')
  await expect(page.getByRole('button', { name: 'Add service' })).toHaveCount(0)

  await moveWithReason(page, 'Roll back to In progress', 'In progress', 'Wrong part was billed')
  // Back in progress the lines can be edited again.
  await expect(page.getByRole('button', { name: 'Add service' })).toBeVisible()

  const audit = await openOrderAudit(page, orderId)
  const rollback = audit.getByRole('row').filter({ hasText: 'Rollback' })
  await expect(rollback).toHaveCount(1)
  await expect(rollback).toContainText('READY')
  await expect(rollback).toContainText('IN_PROGRESS')
  await expect(rollback).toContainText('Wrong part was billed')
})

test('scenario 4: after a vehicle transfer the new owner does not see the first customer order', async ({
  page,
  browser,
}) => {
  const id = suffix()
  await signIn(page, ADMIN_USERNAME, ADMIN_PASSWORD)
  const first = await createCustomer(page, `Fay First ${id}`)
  const second = await createCustomer(page, `Ned Next ${id}`)
  await createCustomerLogin(page, first, `fay.${id}`)
  await createCustomerLogin(page, second, `ned.${id}`)
  const vehicle = await createVehicle(page, first, id)
  const orderId = await createOrder(page, first, vehicle, null)

  // Transfer the vehicle to the second customer.
  await page.goto(`/vehicles/${vehicle.id}/edit`)
  await page.getByLabel('Find customer', { exact: true }).fill(second.fullName)
  await page.getByRole('button', { name: 'Search', exact: true }).click()
  await page.getByRole('button', { name: `Choose ${second.fullName}` }).click()
  await expect(
    page.getByText(
      `Saving moves this vehicle from ${first.fullName} to ${second.fullName}. Its existing work orders stay with ${first.fullName}.`,
    ),
  ).toBeVisible()
  await page.getByRole('button', { name: 'Save changes' }).click()
  await expect(page.getByText(`Vehicle Skoda Octavia was saved and now belongs to ${second.fullName}.`)).toBeVisible()

  // The new owner has the vehicle but not the previous owner's order.
  const newOwner = await signedInPage(browser, `ned.${id}`, PASSWORD)
  await expect(newOwner.getByText('You have no orders yet.')).toBeVisible()
  await newOwner.getByRole('link', { name: 'My vehicles' }).click()
  await expect(newOwner.getByText(vehicle.plate)).toBeVisible()
  await newOwner.goto(`/portal/orders/${orderId}`)
  await expect(newOwner.getByText('You are not allowed to perform this operation.')).toBeVisible()
  await newOwner.context().close()

  // The former owner keeps the order placed under their name but no longer lists the vehicle.
  const formerOwner = await signedInPage(browser, `fay.${id}`, PASSWORD)
  await expect(formerOwner.getByRole('table', { name: 'My orders' }).getByRole('link', { name: `Order #${orderId}` })).toBeVisible()
  await formerOwner.getByRole('link', { name: 'My vehicles' }).click()
  await expect(formerOwner.getByRole('heading', { name: 'My vehicles' })).toBeVisible()
  await expect(formerOwner.getByText(vehicle.plate)).toHaveCount(0)
  await formerOwner.context().close()
})
