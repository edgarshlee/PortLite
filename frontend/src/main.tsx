import { StrictMode } from 'react'
import { createRoot } from 'react-dom/client'
import { createBrowserRouter, Navigate, RouterProvider } from 'react-router'
import { AuthProvider } from './auth'
import { AppShell, Home } from './components'
import { BookingListPage } from './pages/BookingListPage'
import { LoginPage } from './pages/LoginPage'
import { QuoteDetailPage } from './pages/QuoteDetailPage'
import { QuoteListPage } from './pages/QuoteListPage'
import { QuoteNewPage } from './pages/QuoteNewPage'
import './styles.css'

const router = createBrowserRouter([
  { path: '/login', element: <LoginPage /> },
  { path: '/', element: <Home /> },
  {
    element: <AppShell />,
    children: [
      { path: '/quotes', element: <QuoteListPage /> },
      { path: '/quotes/:id', element: <QuoteDetailPage /> },
      { path: '/bookings', element: <BookingListPage /> },
    ],
  },
  {
    element: <AppShell role="SHIPPER" />,
    children: [{ path: '/quotes/new', element: <QuoteNewPage /> }],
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
