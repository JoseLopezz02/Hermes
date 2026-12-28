import { i18n } from '@lingui/core'
import { I18nProvider } from '@lingui/react'
import { useSyncExternalStore } from 'react'
import { BrowserRouter, Route, Routes } from 'react-router'
import { currentLocale } from './i18n/i18n.ts'
import { PLANNED } from './layout/navigation.ts'
import { Shell } from './layout/Shell.tsx'
import { ChoosePasswordPage } from './pages/ChoosePasswordPage.tsx'
import { HomePage } from './pages/HomePage.tsx'
import { LoginPage } from './pages/LoginPage.tsx'
import { NotFoundPage } from './pages/NotFoundPage.tsx'
import { NotImplementedPage } from './pages/NotImplementedPage.tsx'
import { PaymentPage } from './pages/PaymentPage.tsx'
import { PaymentsPage } from './pages/PaymentsPage.tsx'
import { RequireSession } from './session/RequireSession.tsx'
import { SessionProvider } from './session/SessionProvider.tsx'

const onLocaleChange = (listener: () => void) => i18n.on('change', listener)

export default function App() {
  // A new language renders the whole panel again, so any function can use `t` or read the locale
  useSyncExternalStore(onLocaleChange, currentLocale)

  return (
    <I18nProvider i18n={i18n}>
      {/* The filters live in the address. As a transition, a checkbox would go back for a moment after a click. */}
      <BrowserRouter useTransitions={false}>
        <SessionProvider>
          <Routes>
            <Route path="login" element={<LoginPage />} />
            <Route path="choose-password" element={<ChoosePasswordPage />} />
            <Route element={<RequireSession />}>
              <Route element={<Shell />}>
                <Route index element={<HomePage />} />
                <Route path="payments" element={<PaymentsPage />} />
                <Route path="payments/:id" element={<PaymentPage />} />
                {PLANNED.flatMap((group) => group.items).map((item) => (
                  <Route key={item.path} path={item.path} element={<NotImplementedPage item={item} />} />
                ))}
                <Route path="*" element={<NotFoundPage />} />
              </Route>
            </Route>
          </Routes>
        </SessionProvider>
      </BrowserRouter>
    </I18nProvider>
  )
}
