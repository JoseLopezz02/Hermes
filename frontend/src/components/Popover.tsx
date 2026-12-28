import { useEffect, useRef, useState, type ReactNode } from 'react'
import styles from './Popover.module.css'

type Props = {
  trigger: ReactNode
  triggerClass: string
  label?: string
  align?: 'start' | 'end'
  children: (close: () => void) => ReactNode
}

/** A button that opens a small panel. Escape, a click outside or leaving it with Tab closes it. */
export function Popover({ trigger, triggerClass, label, align = 'start', children }: Props) {
  const [open, setOpen] = useState(false)
  const root = useRef<HTMLDivElement>(null)
  const button = useRef<HTMLButtonElement>(null)

  useEffect(() => {
    if (!open) return
    const closeOutside = (event: PointerEvent) => {
      if (!root.current?.contains(event.target as Node)) setOpen(false)
    }
    const opener = button.current
    document.addEventListener('pointerdown', closeOutside)
    return () => {
      document.removeEventListener('pointerdown', closeOutside)
      // The panel had the focus and is gone, so the keyboard continues from the button
      if (document.activeElement === document.body) opener?.focus()
    }
  }, [open])

  return (
    <div
      ref={root}
      className={styles.root}
      onKeyDown={(event) => {
        if (event.key === 'Escape') setOpen(false)
      }}
      onBlur={(event) => {
        // No relatedTarget: the focus left the window or went to something that can't have it
        if (event.relatedTarget && !root.current?.contains(event.relatedTarget)) setOpen(false)
      }}
    >
      <button
        ref={button}
        type="button"
        className={triggerClass}
        aria-label={label}
        aria-expanded={open}
        onClick={() => setOpen(!open)}
      >
        {trigger}
      </button>
      {open && (
        <div className={styles.panel} data-align={align}>
          {children(() => setOpen(false))}
        </div>
      )}
    </div>
  )
}
