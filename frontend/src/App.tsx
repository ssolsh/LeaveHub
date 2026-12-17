import { useEffect, useState } from 'react'
import type { FormEvent } from 'react'
import { api, ApiError } from './api'
import type { User } from './api'
import { Approvals, Employees, SearchRequests, StatisticsView } from './Admin'
import Organization from './Organization'
import EmployeePage from './EmployeePage'
import { messageOf, NotifyProvider } from './ui'

const ADMIN_TABS = [
  { id: 'approvals', label: '승인 대기', view: Approvals },
  { id: 'search', label: '신청 검색', view: SearchRequests },
  { id: 'employees', label: '직원별 연차', view: Employees },
  { id: 'organization', label: '부서와 직원', view: Organization },
  { id: 'statistics', label: '통계', view: StatisticsView },
] as const

export default function App() {
  const [user, setUser] = useState<User | null>(null)
  const [checked, setChecked] = useState(false)
  const [tab, setTab] = useState<string>('approvals')

  useEffect(() => {
    api
      .me()
      .then(setUser, () => {})
      .finally(() => setChecked(true))
    const out = () => setUser(null)
    window.addEventListener('logged-out', out)
    return () => window.removeEventListener('logged-out', out)
  }, [])

  if (!checked) return null
  if (!user) return <Login onLogin={setUser} />

  const admin = user.role === 'ADMIN'
  const View = ADMIN_TABS.find((t) => t.id === tab)!.view
  return (
    <NotifyProvider>
      <header className="top">
        <span className="logo">LeaveHub</span>
        {admin && (
          <nav aria-label="관리 메뉴">
            {ADMIN_TABS.map((t) => (
              <button
                key={t.id}
                type="button"
                className="tab"
                aria-current={t.id === tab ? 'page' : undefined}
                onClick={() => setTab(t.id)}
              >
                {t.label}
              </button>
            ))}
          </nav>
        )}
        <span className="who">
          {user.name} ({user.employeeId})
        </span>
        <button
          type="button"
          className="plain"
          onClick={() => {
            void api.logout().catch(() => {})
            setUser(null)
          }}
        >
          로그아웃
        </button>
      </header>
      <main>{admin ? <View user={user} /> : <EmployeePage user={user} />}</main>
    </NotifyProvider>
  )
}

function Login({ onLogin }: { onLogin: (user: User) => void }) {
  const [id, setId] = useState('')
  const [password, setPassword] = useState('')
  const [error, setError] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)

  async function submit(e: FormEvent) {
    e.preventDefault()
    setBusy(true)
    setError(null)
    try {
      onLogin(await api.login(Number(id), password))
    } catch (err) {
      setError(err instanceof ApiError && err.status === 400 ? '사번은 숫자로 입력해 주세요.' : messageOf(err))
      setBusy(false)
    }
  }

  return (
    <div className="login">
      <form onSubmit={submit}>
        <div className="rings" aria-hidden="true">
          <i />
          <i />
        </div>
        <h1>LeaveHub</h1>
        <p>사번으로 로그인해 휴가를 신청하고 관리하세요.</p>
        <label>
          사번
          <input
            inputMode="numeric"
            pattern="[0-9]+"
            title="숫자로 된 사번"
            autoComplete="username"
            required
            autoFocus
            value={id}
            onChange={(e) => setId(e.target.value)}
          />
        </label>
        <label>
          비밀번호
          <input
            type="password"
            autoComplete="current-password"
            required
            value={password}
            onChange={(e) => setPassword(e.target.value)}
          />
        </label>
        {error && (
          <p className="error" role="alert">
            {error}
          </p>
        )}
        <button type="submit" className="primary" disabled={busy}>
          로그인
        </button>
      </form>
    </div>
  )
}
