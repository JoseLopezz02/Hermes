import { t } from '@lingui/core/macro'
import { useEffect, useRef, useState, type SyntheticEvent } from 'react'
import { ApiError } from '../api/client.ts'
import { runAction, type PaymentAction } from '../api/dashboard.ts'
import type { PaymentDetail } from '../api/types.ts'
import fieldStyles from '../components/Field.module.css'
import { amountExample, formatMoney, parseMoney, toTyped } from '../lib/money.ts'
import styles from './ActionDialog.module.css'

type Props = {
  action: PaymentAction
  payment: PaymentDetail
  onClose: () => void
  /** The bank answered, or Hermes says that the payment changed. `amount` is what was asked for. */
  onDone: (after: PaymentDetail, amount: number) => void
}

export function ActionDialog({ action, payment, onClose, onDone }: Props) {
  const dialog = useRef<HTMLDialogElement>(null)
  const { amount: total, currency } = payment
  const [refundText, setRefundText] = useState(toTyped(total, currency))
  const [running, setRunning] = useState(false)
  const [problem, setProblem] = useState('')
  // One key for each request. Trying the same request again sends the same key, so it can't happen twice.
  const sent = useRef<{ amount: number; key: string } | null>(null)

  useEffect(() => dialog.current?.showModal(), [])

  const typed = parseMoney(refundText, currency)
  const amount = action === 'refund' ? typed : total
  const most = formatMoney(total, currency)
  const example = amountExample(currency)
  const { title, explanation, button } = wording(action, amount === null ? '' : formatMoney(amount, currency))

  const submit = async (event: SyntheticEvent) => {
    event.preventDefault()
    if (amount === null || amount === 0) return setProblem(t`Write an amount like ${example}.`)
    if (amount > total) return setProblem(t`You can refund ${most} at most.`)

    if (sent.current?.amount !== amount) sent.current = { amount, key: crypto.randomUUID() }
    setProblem('')
    setRunning(true)
    try {
      onDone(await runAction(action, payment.id, sent.current.key, action === 'refund' ? amount : undefined), amount)
    } catch (error) {
      setProblem(whyNot(error))
      setRunning(false)
    }
  }

  return (
    <dialog
      ref={dialog}
      className={styles.dialog}
      aria-labelledby="action-title"
      // Closing while the bank is asked would hide the answer
      onCancel={(event) => running && event.preventDefault()}
      onClose={onClose}
    >
      <form onSubmit={submit}>
        <h2 id="action-title">{title}</h2>
        <p>{explanation}</p>
        {action === 'refund' && (
          <div className={fieldStyles.field}>
            <label htmlFor="refund-amount">{t`Amount in ${currency}`}</label>
            <input
              id="refund-amount"
              inputMode="decimal"
              autoComplete="off"
              value={refundText}
              onChange={(event) => {
                setRefundText(event.target.value)
                setProblem('')
              }}
              aria-invalid={problem !== '' && (amount === null || amount === 0 || amount > total)}
              aria-describedby="refund-hint"
              disabled={running}
              autoFocus
            />
            <p className={fieldStyles.hint} id="refund-hint">
              {t`Up to ${most}. A payment can be refunded once, so the rest can’t be refunded later.`}
            </p>
          </div>
        )}
        {problem && (
          <p className={styles.problem} role="alert">
            {problem}
          </p>
        )}
        <div className={styles.buttons}>
          {/* Not "Cancel": next to "Void", nobody would know what it cancels */}
          <button type="button" className="button" disabled={running} onClick={() => dialog.current?.close()}>
            {t`Go back`}
          </button>
          <button type="submit" className="button primary" disabled={running}>
            {running ? t`Asking the bank…` : button}
          </button>
        </div>
      </form>
    </dialog>
  )
}

/** `money` is empty while the amount in the refund box can't be read. */
function wording(action: PaymentAction, money: string) {
  switch (action) {
    case 'capture':
      return {
        title: t`Capture ${money}?`,
        explanation: t`The bank takes the money it is holding on the shopper’s card. To give it back later, you refund the payment.`,
        button: t`Capture ${money}`,
      }
    case 'void':
      return {
        title: t`Void ${money}?`,
        explanation: t`The bank releases the money and the shopper isn’t charged. A voided payment can’t be captured later.`,
        button: t`Void payment`,
      }
    case 'refund':
      return {
        title: t`Refund this payment`,
        explanation: t`The bank gives the money back to the shopper’s card.`,
        button: money ? t`Refund ${money}` : t`Refund`,
      }
  }
}

function whyNot(error: unknown): string {
  if (!(error instanceof ApiError)) return t`The panel has a problem. Reload the page.`
  if (error.outcomeUnknown) {
    return t`Hermes didn’t confirm it. You can press the button again: it will never happen twice.`
  }
  if (import.meta.env.DEV && [403, 404, 405].includes(error.status!)) {
    return `${t`Waiting for the backend`}: ${error.endpoint} · ${error.status}`
  }
  return error.message || t`Hermes refused it. Reload the page to see the payment as it is now.`
}
