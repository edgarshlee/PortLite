import { createContext, useCallback, useContext, useEffect, useState, type ReactNode } from 'react'
import { api, loadSession, saveSession, UNAUTHORIZED_EVENT, type Session, type User } from './api'

interface AuthState {
  user: User | null
  /** 직접 로그아웃이 아니라 토큰 만료로 로그아웃되었는지 */
  expired: boolean
  login: (email: string, password: string) => Promise<User>
  logout: () => void
}

const AuthContext = createContext<AuthState | null>(null)

export function AuthProvider({ children }: { children: ReactNode }) {
  const [session, setSession] = useState<Session | null>(loadSession)
  const [expired, setExpired] = useState(false)

  useEffect(() => {
    const expire = () => {
      setSession(null)
      setExpired(true)
    }
    window.addEventListener(UNAUTHORIZED_EVENT, expire)
    return () => window.removeEventListener(UNAUTHORIZED_EVENT, expire)
  }, [])

  const login = useCallback(async (email: string, password: string) => {
    const result = await api<{ accessToken: string; user: User }>('/api/auth/login', {
      method: 'POST',
      body: { email, password },
    })
    const next = { token: result.accessToken, user: result.user }
    saveSession(next)
    setSession(next)
    setExpired(false)
    return result.user
  }, [])

  const logout = useCallback(() => {
    saveSession(null)
    setSession(null)
    setExpired(false)
  }, [])

  return <AuthContext.Provider value={{ user: session?.user ?? null, expired, login, logout }}>{children}</AuthContext.Provider>
}

// eslint-disable-next-line react-refresh/only-export-components
export function useAuth(): AuthState {
  const state = useContext(AuthContext)
  if (!state) throw new Error('AuthProvider 밖에서 useAuth를 호출했습니다.')
  return state
}
