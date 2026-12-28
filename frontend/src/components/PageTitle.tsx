/** The name of the browser tab. React moves it to the head of the document. */
export function PageTitle({ children }: { children: string }) {
  return <title>{`${children} · Hermes`}</title>
}
