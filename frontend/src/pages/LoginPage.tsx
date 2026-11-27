import { useState, type FormEvent } from 'react'
import { Navigate, useLocation, useNavigate } from 'react-router'
import type { ApiError } from '../api'
import { useAuth } from '../auth'
import { ErrorNote } from '../components'

const DEMO_PASSWORD = 'portlite1!'

const DEMO_ACCOUNTS = [
  { email: 'shipper1@portlite.dev', company: '한빛무역', role: '화주' },
  { email: 'shipper2@portlite.dev', company: '새솔전자', role: '화주' },
  { email: 'operator@portlite.dev', company: 'PortLite 포워딩', role: '운영자' },
]

export function LoginPage() {
  const { user, expired, login } = useAuth()
  const navigate = useNavigate()
  const from = (useLocation().state as { from?: string } | null)?.from ?? '/'
  const [email, setEmail] = useState('')
  const [password, setPassword] = useState('')
  const [error, setError] = useState<ApiError | null>(null)
  const [busy, setBusy] = useState(false)

  if (user) return <Navigate to={from} replace />

  async function signIn(nextEmail: string, nextPassword: string) {
    setBusy(true)
    setError(null)
    try {
      await login(nextEmail, nextPassword)
      navigate(from, { replace: true })
    } catch (e) {
      setError(e as ApiError)
    } finally {
      setBusy(false)
    }
  }

  function submit(event: FormEvent) {
    event.preventDefault()
    void signIn(email, password)
  }

  return (
    <main className="login">
      <div className="login-intro">
        <p className="wordmark wordmark--large">PortLite</p>
        <p>해상 운송 견적을 받고, 부킹을 요청하고, 승인까지 한곳에서 처리합니다.</p>
      </div>

      <form className="panel login-form" onSubmit={submit}>
        <h1>로그인</h1>
        {expired && <p className="notice">로그인 시간이 만료되었습니다. 다시 로그인하면 보던 화면으로 돌아갑니다.</p>}
        <label className="field">
          <span>이메일</span>
          <input type="email" autoComplete="username" required value={email} onChange={(e) => setEmail(e.target.value)} />
        </label>
        <label className="field">
          <span>비밀번호</span>
          <input type="password" autoComplete="current-password" required value={password} onChange={(e) => setPassword(e.target.value)} />
        </label>
        <ErrorNote error={error} />
        <button className="button button--primary" disabled={busy}>
          로그인
        </button>
      </form>

      <section className="panel demo-accounts" aria-labelledby="demo-title">
        <h2 id="demo-title">데모 계정으로 둘러보기</h2>
        <p className="muted">비밀번호는 모두 {DEMO_PASSWORD} 입니다.</p>
        <ul>
          {DEMO_ACCOUNTS.map((account) => (
            <li key={account.email}>
              <button type="button" className="demo-account" disabled={busy} onClick={() => void signIn(account.email, DEMO_PASSWORD)}>
                <strong>{account.company}</strong>
                <span className="muted">
                  {account.role}, {account.email}
                </span>
              </button>
            </li>
          ))}
        </ul>
      </section>
    </main>
  )
}
