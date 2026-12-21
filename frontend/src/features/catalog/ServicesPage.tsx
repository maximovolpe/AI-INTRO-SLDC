import { CatalogList, type CatalogColumn } from './CatalogList'
import { deleteService, listServices, updateService, type RepairService } from './catalogApi'
import { formatAmount } from './catalogSupport'

const COLUMNS: readonly CatalogColumn<RepairService>[] = [
  { header: 'Code', cell: (service) => service.code },
  { header: 'Name', cell: (service) => service.name },
  { header: 'Price per job', numeric: true, cell: (service) => formatAmount(service.price) },
  {
    header: 'Standard hours (informational)',
    numeric: true,
    cell: (service) => formatAmount(service.standardHours),
  },
]

function describe(service: RepairService): string {
  return `${service.code} ${service.name}`
}

function setActive(service: RepairService, active: boolean): Promise<RepairService> {
  const { code, name, standardHours, price } = service
  return updateService(service.id, { code, name, standardHours, price, active })
}

function remove(service: RepairService): Promise<void> {
  return deleteService(service.id)
}

/** ADMIN price list of services: a flat price per job; the standard hours are shown for planning only. */
export function ServicesPage() {
  return (
    <CatalogList
      title="Services"
      noun={{ one: 'service', many: 'services' }}
      basePath="/services"
      newLabel="New service"
      columns={COLUMNS}
      describe={describe}
      load={listServices}
      setActive={setActive}
      remove={remove}
    />
  )
}
