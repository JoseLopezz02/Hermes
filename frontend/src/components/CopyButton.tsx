import { t } from '@lingui/core/macro'
import { useEffect, useState } from 'react'
import { Icon } from './Icon.tsx'
import styles from './CopyButton.module.css'

export function CopyButton({ value, label }: { value: string; label: string }) {
  const [copied, setCopied] = useState(false)

  useEffect(() => {
    if (!copied) return
    const timer = setTimeout(() => setCopied(false), 1500)
    return () => clearTimeout(timer)
  }, [copied])

  return (
    <button
      type="button"
      className={styles.copy}
      data-copied={copied || undefined}
      aria-label={copied ? t`Copied` : label}
      title={copied ? t`Copied` : label}
      onClick={() => navigator.clipboard.writeText(value).then(() => setCopied(true))}
    >
      <Icon name={copied ? 'check' : 'copy'} size={15} />
    </button>
  )
}
