import { useId } from 'react'
import { FEATHER_1, FEATHER_2, LETTER } from './markPaths.ts'

/** The winged H of `assets/Golden Winged H App Icon.png`, traced as a vector and without its background. */
export function Mark({ height = 22 }: { height?: number }) {
  const gold = useId()
  return (
    <svg height={height} viewBox="228 418 780 417" role="img" aria-label="Hermes">
      <defs>
        <linearGradient id={gold} x1="0" y1="0" x2="0.35" y2="1">
          <stop offset="0" stopColor="#ffdd7f" />
          <stop offset="0.5" stopColor="#f6b64a" />
          <stop offset="1" stopColor="#cf8330" />
        </linearGradient>
      </defs>
      <path fill={`url(#${gold})`} d={`${FEATHER_1}${FEATHER_2}${LETTER}`} />
    </svg>
  )
}
