import { createContext, useCallback, useContext, useEffect, useRef, useState } from 'react'
import type { FormEvent, ReactNode } from 'react'
import { api, ApiError } from './api'
import type { History, Status } from './api'
import { formatTime, STATUS_LABEL } from './format'

export function StatusBadge({ status }: { status: Status }) {
  return <span className={`badge ${status.toLowerCase()}`}>{STATUS_LABEL[status]}</span>
}

/** 09~17시 중 휴가 구간을 칠한 막대 */
export function HourBar({ start, end }: { start: number; end: number }) {
  return (
    <span className="hourbar" aria-hidden="true">
      {Array.from({ length: 8 }, (_, i) => (
        <i key={i} className={i + 9 >= start && i + 9 < end ? 'on' : ''} />
      ))}
    </span>
  )
}

type Notice = { kind: 'ok' | 'error'; text: string }
type Notify = (notice: Notice) => void
const NotifyContext = createContext<Notify>(() => {})
export const useNotify = () => useContext(NotifyContext)

export function NotifyProvider({ children }: { children: ReactNode }) {
  const [notice, setNotice] = useState<(Notice & { id: number }) | null>(null)
  const next = useRef(0)
  const notify = useCallback<Notify>((n) => setNotice({ ...n, id: ++next.current }), [])
  useEffect(() => {
    if (!notice) return
    const timer = setTimeout(() => setNotice(null), notice.kind === 'ok' ? 4000 : 9000)
    return () => clearTimeout(timer)
  }, [notice])
  return (
    <NotifyContext.Provider value={notify}>
      {children}
      <div className="notice-area" role="status" aria-live="polite">
        {notice && (
          <div key={notice.id} className={`notice ${notice.kind}`}>
            <span>{notice.text}</span>
            <button type="button" className="plain" onClick={() => setNotice(null)} aria-label="알림 닫기">
              닫기
            </button>
          </div>
        )}
      </div>
    </NotifyContext.Provider>
  )
}

export const messageOf = (e: unknown) => (e instanceof Error ? e.message : '처리하지 못했습니다. 다시 시도해 주세요.')

/** 조회 결과. 조건이 바뀌면 다시 불러오고, 늦게 도착한 이전 응답은 버린다. */
export function useLoad<T>(load: () => Promise<T>, deps: unknown[]) {
  const [data, setData] = useState<T | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [version, setVersion] = useState(0)
  useEffect(() => {
    let current = true
    load().then(
      (d) => {
        if (current) {
          setData(d)
          setError(null)
        }
      },
      (e) => {
        if (!current) return
        setError(messageOf(e))
        if (e instanceof ApiError && e.status === 401) window.dispatchEvent(new Event('logged-out'))
      },
    )
    return () => {
      current = false
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [...deps, version])
  const reload = useCallback(() => setVersion((v) => v + 1), [])
  return { data, error, reload }
}

export function Dialog(props: {
  title: string
  confirm: string
  danger?: boolean
  onConfirm: () => Promise<void>
  onClose: () => void
  children?: ReactNode
}) {
  const ref = useRef<HTMLDialogElement>(null)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string | null>(null)
  useEffect(() => {
    const dialog = ref.current
    if (dialog && !dialog.open) dialog.showModal()
  }, [])
  async function submit(e: FormEvent) {
    e.preventDefault()
    setBusy(true)
    setError(null)
    try {
      await props.onConfirm()
      props.onClose()
    } catch (err) {
      setError(messageOf(err))
      setBusy(false)
    }
  }
  return (
    <dialog ref={ref} onClose={props.onClose}>
      <form onSubmit={submit}>
        <h2>{props.title}</h2>
        {props.children}
        {error && (
          <p className="error" role="alert">
            {error}
          </p>
        )}
        <div className="actions">
          <button type="button" onClick={props.onClose}>
            닫기
          </button>
          <button type="submit" className={props.danger ? 'danger' : 'primary'} disabled={busy}>
            {props.confirm}
          </button>
        </div>
      </form>
    </dialog>
  )
}

export function HistoryDialog({ requestId, onClose }: { requestId: number; onClose: () => void }) {
  const ref = useRef<HTMLDialogElement>(null)
  const { data, error } = useLoad<History[]>(() => api.history(requestId), [requestId])
  useEffect(() => {
    const dialog = ref.current
    if (dialog && !dialog.open) dialog.showModal()
  }, [])
  return (
    <dialog ref={ref} onClose={onClose}>
      <h2>신청 {requestId}번 처리 이력</h2>
      {error && <p className="error">{error}</p>}
      {data?.length === 0 && <p className="empty">아직 처리되지 않은 신청입니다.</p>}
      <ol className="history">
        {data?.map((h, i) => (
          <li key={i}>
            <StatusBadge status={h.action} />
            <div>
              <strong>{h.actor}</strong> <time>{formatTime(h.actedAt)}</time>
              <p>{h.note}</p>
            </div>
          </li>
        ))}
      </ol>
      <div className="actions">
        <button type="button" onClick={onClose}>
          닫기
        </button>
      </div>
    </dialog>
  )
}

export function Pager(props: { page: number; size: number; total: number; onChange: (page: number) => void }) {
  const last = Math.max(0, Math.ceil(props.total / props.size) - 1)
  return (
    <nav className="pager" aria-label="페이지">
      <span>전체 {props.total.toLocaleString('ko-KR')}건</span>
      <button type="button" disabled={props.page <= 0} onClick={() => props.onChange(props.page - 1)}>
        이전
      </button>
      <span>
        {props.page + 1} / {last + 1}
      </span>
      <button type="button" disabled={props.page >= last} onClick={() => props.onChange(props.page + 1)}>
        다음
      </button>
    </nav>
  )
}
