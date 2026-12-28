import { t } from '@lingui/core/macro'
import { Component, type ReactNode } from 'react'

/** A bug in one page shows this instead of an empty window. Give it a new `key` to try again. */
export class ErrorBoundary extends Component<{ children: ReactNode }, { failed: boolean }> {
  state = { failed: false }

  static getDerivedStateFromError() {
    return { failed: true }
  }

  render() {
    if (!this.state.failed) return this.props.children
    return (
      <div className="page">
        <h1>{t`This page stopped working`}</h1>
        <p className="lead">{t`It is a problem in the panel. Your payments are not affected.`}</p>
        <button type="button" className="button" onClick={() => window.location.reload()}>
          {t`Reload the page`}
        </button>
      </div>
    )
  }
}
