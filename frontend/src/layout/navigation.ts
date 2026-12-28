import type { MessageDescriptor } from '@lingui/core'
import { msg } from '@lingui/core/macro'
import type { IconName } from '../components/Icon.tsx'

export type NavItem = { path: string; label: MessageDescriptor; icon?: IconName }

/** A page of the menu that nobody has built yet. `about` says what it will show. */
export type PlannedItem = NavItem & { about: MessageDescriptor }

export const MAIN: NavItem[] = [
  { path: '/', label: msg`Home`, icon: 'home' },
  { path: '/payments', label: msg`Payments`, icon: 'card' },
]

/** When a page is built, give it its own route in App.tsx and move it out of here. */
export const PLANNED: { label: MessageDescriptor; icon: IconName; items: PlannedItem[] }[] = [
  {
    label: msg`Money`,
    icon: 'wallet',
    items: [
      { path: '/balance', label: msg`Balance`, about: msg`What you have earned, and when the bank will pay it.` },
      { path: '/ledger', label: msg`Ledger`, about: msg`Every movement of your money, line by line.` },
      { path: '/settlements', label: msg`Settlements`, about: msg`What the bank paid you, matched with your payments.` },
    ],
  },
  {
    label: msg`Developers`,
    icon: 'code',
    items: [
      { path: '/api-keys', label: msg`API keys`, about: msg`The keys your shop uses to call Hermes.` },
      { path: '/webhooks', label: msg`Webhooks`, about: msg`The messages Hermes sends to your shop, and the ones that failed.` },
      { path: '/request-log', label: msg`Request log`, about: msg`Every request your shop made, and its answer.` },
    ],
  },
  {
    label: msg`Settings`,
    icon: 'gear',
    items: [
      { path: '/business', label: msg`Business`, about: msg`The name, time zone and contact details of your shop.` },
      { path: '/team', label: msg`Team`, about: msg`Who can sign in to this panel.` },
    ],
  },
]
