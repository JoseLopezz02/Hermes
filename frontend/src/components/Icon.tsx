import type { ReactNode } from 'react'

// Drawn on a 20 × 20 grid with one line weight, in the colour of the text around them.
const SHAPES = {
  home: <path d="M3 9.2 10 3.5l7 5.7V16a1 1 0 0 1-1 1h-3.5v-4.5h-5V17H4a1 1 0 0 1-1-1z" />,
  card: <path d="M3.5 4.5h13a1 1 0 0 1 1 1v9a1 1 0 0 1-1 1h-13a1 1 0 0 1-1-1v-9a1 1 0 0 1 1-1zM2.5 8.25h15" />,
  wallet: <path d="M15.5 6.5V4.5a1 1 0 0 0-1-1h-10a2 2 0 0 0 0 4h11a1 1 0 0 1 1 1v7a1 1 0 0 1-1 1h-11a2 2 0 0 1-2-2v-9M16.5 10.5h-3a1.5 1.5 0 0 0 0 3h3" />,
  code: <path d="m6 6.5-3.5 3.5L6 13.5M14 6.5l3.5 3.5-3.5 3.5M11.5 4.5l-3 11" />,
  gear: (
    <path d="M10 12.5a2.5 2.5 0 1 0 0-5 2.5 2.5 0 0 0 0 5zM8.6 2.8h2.8l.4 2 1.5.9 1.9-.7 1.4 2.4-1.5 1.3v1.8l1.5 1.3-1.4 2.4-1.9-.7-1.5.9-.4 2H8.6l-.4-2-1.5-.9-1.9.7-1.4-2.4 1.5-1.3V8.7L3.4 7.4 4.8 5l1.9.7 1.5-.9z" />
  ),
  search: <path d="M9 14.5a5.5 5.5 0 1 0 0-11 5.5 5.5 0 0 0 0 11zM13 13l4 4" />,
  filter: <path d="M3 4.5h14l-5.5 6.25V16l-3-1.5v-3.75z" />,
  chevron: <path d="m5.5 8 4.5 4.5L14.5 8" />,
  copy: <path d="M7.5 7.5h8a1 1 0 0 1 1 1v8a1 1 0 0 1-1 1h-8a1 1 0 0 1-1-1v-8a1 1 0 0 1 1-1zM13.5 7.5v-4a1 1 0 0 0-1-1h-9a1 1 0 0 0-1 1v9a1 1 0 0 0 1 1h3" />,
  check: <path d="m4 10.5 4 4 8-9" />,
  cross: <path d="m5 5 10 10M15 5 5 15" />,
  arrow: <path d="M3.5 10h13M11.5 5l5 5-5 5" />,
  open: <path d="M6 14 14 6M7.5 6H14v6.5" />,
  dash: <path d="M4.5 10h11" />,
  circle: <path d="M10 16.5a6.5 6.5 0 1 0 0-13 6.5 6.5 0 0 0 0 13z" />,
  clock: <path d="M10 17a7 7 0 1 0 0-14 7 7 0 0 0 0 14zM10 6v4l2.75 2" />,
  person: <path d="M10 9.5a3 3 0 1 0 0-6 3 3 0 0 0 0 6zM4 16.5c.6-3 2.8-4.5 6-4.5s5.4 1.5 6 4.5" />,
  warning: <path d="M10 3.5 17.5 16h-15zM10 8.5v3.25M10 13.9v.1" />,
  refresh: <path d="M16.5 10a6.5 6.5 0 1 1-2-4.7M16.5 2.75V6H13.25" />,
  menu: <path d="M3 5.5h14M3 10h14M3 14.5h14" />,
  eye: <path d="M2 10s2.8-5 8-5 8 5 8 5-2.8 5-8 5-8-5-8-5zM10 12.25a2.25 2.25 0 1 0 0-4.5 2.25 2.25 0 0 0 0 4.5z" />,
} satisfies Record<string, ReactNode>

export type IconName = keyof typeof SHAPES

export function Icon({ name, size = 18 }: { name: IconName; size?: number }) {
  return (
    <svg
      width={size}
      height={size}
      viewBox="0 0 20 20"
      fill="none"
      stroke="currentColor"
      strokeWidth="1.6"
      strokeLinecap="round"
      strokeLinejoin="round"
      aria-hidden="true"
      style={{ flex: 'none' }}
    >
      {SHAPES[name]}
    </svg>
  )
}
