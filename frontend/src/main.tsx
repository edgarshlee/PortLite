import { StrictMode } from 'react'
import { createRoot } from 'react-dom/client'
import { createBrowserRouter, Navigate, RouterProvider } from 'react-router'
import { AuthProvider } from './auth'
import { AppShell } from './components'
import { BookingAllocationPage } from './pages/BookingAllocationPage'
import { BookingListPage } from './pages/BookingListPage'
import { LoginPage } from './pages/LoginPage'
import { OrderDetailPage } from './pages/OrderDetailPage'
import { OrderListPage } from './pages/OrderListPage'
import { OrderNewPage } from './pages/OrderNewPage'
import { OverviewPage } from './pages/OverviewPage'
import { QuoteDetailPage } from './pages/QuoteDetailPage'
import { QuoteListPage } from './pages/QuoteListPage'
import { QuoteNewPage } from './pages/QuoteNewPage'
import { ShipmentDetailPage } from './pages/ShipmentDetailPage'
import { ShipmentListPage } from './pages/ShipmentListPage'
import 'pretendard/dist/web/variable/pretendardvariable-dynamic-subset.css'
import './styles.css'

// shortcut: 백엔드 마일스톤 API 전 개발용 mock, 실연동(F5) 후 src/mock과 이 줄을 지운다
if (import.meta.env.VITE_MILESTONE_MOCK === '1') await import('./mock/milestoneMock')

const router = createBrowserRouter([
  { path: '/login', element: <LoginPage /> },
  {
    element: <AppShell />,
    children: [
      { path: '/', element: <OverviewPage /> },
      { path: '/quotes', element: <QuoteListPage /> },
      { path: '/quotes/:id', element: <QuoteDetailPage /> },
      { path: '/bookings', element: <BookingListPage /> },
      { path: '/bookings/:id/allocations', element: <BookingAllocationPage /> },
      { path: '/orders', element: <OrderListPage /> },
      { path: '/orders/:id', element: <OrderDetailPage /> },
      { path: '/shipments', element: <ShipmentListPage /> },
      { path: '/shipments/:id', element: <ShipmentDetailPage /> },
    ],
  },
  {
    element: <AppShell role="SHIPPER" />,
    children: [
      { path: '/quotes/new', element: <QuoteNewPage /> },
      { path: '/orders/new', element: <OrderNewPage /> },
    ],
  },
  { path: '*', element: <Navigate to="/" replace /> },
])

createRoot(document.getElementById('root')!).render(
  <StrictMode>
    <AuthProvider>
      <RouterProvider router={router} />
    </AuthProvider>
  </StrictMode>,
)
