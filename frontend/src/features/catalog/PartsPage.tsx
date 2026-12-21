import { CatalogList, type CatalogColumn } from './CatalogList'
import { deletePart, listParts, updatePart, type Part } from './catalogApi'
import { formatAmount } from './catalogSupport'

const COLUMNS: readonly CatalogColumn<Part>[] = [
  { header: 'SKU', cell: (part) => part.sku },
  { header: 'Name', cell: (part) => part.name },
  { header: 'Purchase price', numeric: true, cell: (part) => formatAmount(part.purchasePrice) },
  { header: 'Sale price', numeric: true, cell: (part) => formatAmount(part.salePrice) },
]

function describe(part: Part): string {
  return `${part.sku} ${part.name}`
}

function setActive(part: Part, active: boolean): Promise<Part> {
  const { sku, name, purchasePrice, salePrice } = part
  return updatePart(part.id, { sku, name, purchasePrice, salePrice, active })
}

function remove(part: Part): Promise<void> {
  return deletePart(part.id)
}

/** ADMIN price list of parts with purchase price (what the shop pays, ADMIN only) and sale price (what is charged). */
export function PartsPage() {
  return (
    <CatalogList
      title="Parts"
      noun={{ one: 'part', many: 'parts' }}
      basePath="/parts"
      newLabel="New part"
      columns={COLUMNS}
      describe={describe}
      load={listParts}
      setActive={setActive}
      remove={remove}
    />
  )
}
