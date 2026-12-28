/** Appears only after a moment, so a fast answer doesn't make the page flash. */
export function Loading({ children }: { children: string }) {
  return (
    <p className="loading" role="status">
      {children}
    </p>
  )
}
