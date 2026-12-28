import { t } from '@lingui/core/macro'
import { useId, useState } from 'react'
import { Icon } from './Icon.tsx'
import styles from './Field.module.css'

type Props = {
  label: string
  autoComplete: 'current-password' | 'new-password'
  hint?: string
  autoFocus?: boolean
}

export function PasswordField({ label, autoComplete, hint, autoFocus }: Props) {
  const id = useId()
  const [visible, setVisible] = useState(false)

  return (
    <div className={styles.field}>
      <label htmlFor={id}>{label}</label>
      <div className={styles.withButton}>
        <input
          id={id}
          name="password"
          type={visible ? 'text' : 'password'}
          autoComplete={autoComplete}
          autoFocus={autoFocus}
          aria-describedby={hint ? `${id}-hint` : undefined}
          autoCapitalize="none"
          spellCheck={false}
          required
        />
        <button
          type="button"
          aria-pressed={visible}
          aria-label={t`Show the password`}
          title={visible ? t`Hide the password` : t`Show the password`}
          onClick={() => setVisible(!visible)}
        >
          <Icon name="eye" />
        </button>
      </div>
      {hint && (
        <p className={styles.hint} id={`${id}-hint`}>
          {hint}
        </p>
      )}
    </div>
  )
}
