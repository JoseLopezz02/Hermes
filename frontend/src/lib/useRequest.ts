import { useEffect, useEffectEvent, useState } from 'react'

type Settled<T> = { request?: string; data?: T; error?: unknown }

/**
 * Loads something when the page opens, and again when `key` changes. The previous data stays while the
 * next one loads, so the page doesn't jump.
 */
export function useRequest<T>(key: string, load: (signal: AbortSignal) => Promise<T>) {
  const [round, setRound] = useState(0)
  const [settled, setSettled] = useState<Settled<T>>({})
  const request = `${round} ${key}`

  const start = useEffectEvent(load)

  useEffect(() => {
    const controller = new AbortController()
    start(controller.signal).then(
      (data) => {
        if (!controller.signal.aborted) setSettled({ request, data })
      },
      (error: unknown) => {
        if (!controller.signal.aborted) setSettled({ request, error })
      },
    )
    return () => controller.abort()
  }, [request])

  return {
    data: settled.data,
    error: settled.error,
    loading: settled.request !== request,
    reload: () => setRound((current) => current + 1),
  }
}
