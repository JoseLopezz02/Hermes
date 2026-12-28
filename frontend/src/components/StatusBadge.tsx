import type { PaymentStatus } from '../api/types.ts'
import { statusInfo, type Tone } from '../lib/status.ts'
import { Icon, type IconName } from './Icon.tsx'
import styles from './StatusBadge.module.css'

const TONE_ICON: Record<Tone, IconName> = {
  neutral: 'dash',
  progress: 'arrow',
  attention: 'warning',
  success: 'check',
  danger: 'cross',
}

export function StatusBadge({ status }: { status: PaymentStatus }) {
  const { label, tone } = statusInfo(status)
  const icon = status === 'CREATED' ? 'circle' : status === 'REQUIRED_ACTION' ? 'person' : TONE_ICON[tone]
  return <Badge tone={tone} icon={icon} label={label} />
}

export function Badge({ tone, icon, label }: { tone: Tone; icon?: IconName; label: string }) {
  return (
    <span className={`${styles.badge} ${styles[tone]}`}>
      <Icon name={icon ?? TONE_ICON[tone]} size={14} />
      {label}
    </span>
  )
}
