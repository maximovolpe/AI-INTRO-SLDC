/** Stands in for a screen that a later increment builds, so navigation and guards can be exercised now. */
export function PlaceholderPage({ title }: { title: string }) {
  return (
    <section aria-labelledby="page-title">
      <h1 id="page-title">{title}</h1>
      <p>This screen is not available yet.</p>
    </section>
  )
}
