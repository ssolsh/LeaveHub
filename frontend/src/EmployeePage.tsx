import { useState } from 'react'
import type { FormEvent } from 'react'
import { api } from './api'
import type { Balance, LeaveRequest, User } from './api'
import { days, formatDate, formatHours, thisYear, today, TYPES, won, YEARS } from './format'
import { Dialog, HistoryDialog, HourBar, messageOf, Pager, StatusBadge, useLoad, useNotify } from './ui'

const SIZE = 8

export default function EmployeePage({ user }: { user: User }) {
  const [year, setYear] = useState(thisYear)
  const [page, setPage] = useState(0)
  const [history, setHistory] = useState<number | null>(null)
  const [cancelling, setCancelling] = useState<LeaveRequest | null>(null)
  const notify = useNotify()
  const balance = useLoad(() => api.balance(user.employeeId, year), [user.employeeId, year])
  const requests = useLoad(
    () => api.search({ from: `${year}-01-01`, to: `${year}-12-31`, page, size: SIZE }),
    [year, page],
  )

  function reload() {
    balance.reload()
    requests.reload()
  }

  return (
    <div className="employee">
      <section className="sheet">
        <div className="section-head">
          <h1>내 휴가</h1>
          <label className="inline">
            연도
            <select
              value={year}
              onChange={(e) => {
                setYear(Number(e.target.value))
                setPage(0)
              }}
            >
              {YEARS.map((y) => (
                <option key={y}>{y}</option>
              ))}
            </select>
          </label>
        </div>
        {balance.error && <p className="error">{balance.error}</p>}
        {balance.data && <BalanceView balance={balance.data} />}

        <h2>신청 내역</h2>
        {requests.error && <p className="error">{requests.error}</p>}
        {requests.data?.items.length === 0 ? (
          <p className="empty">{year}년에 신청한 휴가가 없습니다. 날짜와 시간을 골라 첫 휴가를 신청해 보세요.</p>
        ) : (
          <div className="scroll">
            <table>
              <thead>
                <tr>
                  <th>날짜</th>
                  <th>유형</th>
                  <th>시간</th>
                  <th>사유</th>
                  <th>상태</th>
                  <th>
                    <span className="sr">작업</span>
                  </th>
                </tr>
              </thead>
              <tbody>
                {requests.data?.items.map((r) => (
                  <tr key={r.requestId}>
                    <td>{formatDate(r.leaveDate)}</td>
                    <td>{r.leaveType}</td>
                    <td>
                      <HourBar start={r.startHour} end={r.endHour} /> {formatHours(r.startHour, r.endHour)}
                    </td>
                    <td className="wide">{r.reason}</td>
                    <td>
                      <StatusBadge status={r.status} />
                    </td>
                    <td className="row-actions">
                      <button type="button" onClick={() => setHistory(r.requestId)}>
                        이력
                      </button>
                      {r.status === 'PENDING' && (
                        <button type="button" className="danger-text" onClick={() => setCancelling(r)}>
                          신청 취소
                        </button>
                      )}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
        {requests.data && requests.data.total > SIZE && (
          <Pager page={page} size={SIZE} total={requests.data.total} onChange={setPage} />
        )}
      </section>

      <ApplyForm
        onApplied={(date) => {
          notify({ kind: 'ok', text: `${formatDate(date)} 휴가를 신청했습니다. 관리자 승인을 기다리는 중입니다.` })
          setPage(0)
          reload()
        }}
      />

      {history !== null && <HistoryDialog requestId={history} onClose={() => setHistory(null)} />}
      {cancelling && (
        <Dialog
          title="신청을 취소할까요?"
          confirm="신청 취소"
          danger
          onClose={() => setCancelling(null)}
          onConfirm={async () => {
            await api.cancel(cancelling.requestId)
            notify({ kind: 'ok', text: '신청을 취소했습니다.' })
            reload()
          }}
        >
          <p>
            {formatDate(cancelling.leaveDate)} {formatHours(cancelling.startHour, cancelling.endHour)}{' '}
            {cancelling.leaveType}
          </p>
        </Dialog>
      )}
    </div>
  )
}

/** 하루(8시간)를 달력 한 칸으로 그린다. 남은 시간만큼 파란색으로 채운다. */
function BalanceView({ balance: b }: { balance: Balance }) {
  if (b.granted === null || b.carried === null || b.remaining === null) {
    return <p className="empty">{b.year}년 연차가 아직 부여되지 않았습니다. 관리자에게 문의해 주세요.</p>
  }
  const total = b.granted + b.carried
  const settled = b.settlement ? b.settlement.carryHours + b.settlement.paidHours : 0
  const used = total - b.remaining - settled
  const cells = Math.ceil(total / 8)
  return (
    <div className="balance">
      <p className="remaining">
        <strong>{b.closed ? '정산 완료' : `${days(b.remaining)} 남음`}</strong>
        {!b.closed && <span>{b.remaining}시간</span>}
      </p>
      <div className="tiles" role="img" aria-label={`전체 ${total}시간 중 ${b.remaining}시간 남음`}>
        {Array.from({ length: cells }, (_, i) => {
          const fill = Math.min(8, Math.max(0, b.remaining! - i * 8)) / 8
          return (
            <i key={i}>
              <b style={{ height: `${fill * 100}%` }} />
            </i>
          )
        })}
      </div>
      <dl>
        <div>
          <dt>부여</dt>
          <dd>{days(b.granted)}</dd>
        </div>
        <div>
          <dt>작년에서 이월</dt>
          <dd>{days(b.carried)}</dd>
        </div>
        <div>
          <dt>사용</dt>
          <dd>{days(used)}</dd>
        </div>
        {b.settlement && (
          <>
            <div>
              <dt>다음 해로 이월</dt>
              <dd>{days(b.settlement.carryHours)}</dd>
            </div>
            <div>
              <dt>수당 정산</dt>
              <dd>
                {days(b.settlement.paidHours)}, {won(b.settlement.amount)}
              </dd>
            </div>
          </>
        )}
      </dl>
    </div>
  )
}

function ApplyForm({ onApplied }: { onApplied: (date: string) => void }) {
  const [typeId, setTypeId] = useState(1)
  const [date, setDate] = useState('')
  const [range, setRange] = useState<[number, number]>([9, 17])
  const [anchor, setAnchor] = useState<number | null>(null)
  const [reason, setReason] = useState('')
  const [error, setError] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)

  function chooseType(id: number) {
    setTypeId(id)
    setAnchor(null)
    setRange(id === 1 ? [9, 17] : id === 2 ? [9, 13] : [9, 10])
  }

  function chooseHour(hour: number) {
    if (typeId === 2) {
      setRange(hour < 13 ? [9, 13] : [13, 17])
    } else if (typeId === 3) {
      if (anchor === null) {
        setRange([hour, hour + 1])
        setAnchor(hour)
      } else {
        const start = Math.min(anchor, hour)
        setRange([start, Math.min(Math.max(anchor, hour) + 1, start + 7)])
        setAnchor(null)
      }
    }
  }

  async function submit(e: FormEvent) {
    e.preventDefault()
    setBusy(true)
    setError(null)
    try {
      await api.apply({ typeId, date, start: range[0], end: range[1], reason })
      onApplied(date)
      setDate('')
      setReason('')
    } catch (err) {
      setError(messageOf(err))
    } finally {
      setBusy(false)
    }
  }

  return (
    <form className="apply" onSubmit={submit}>
      <h2>휴가 신청</h2>
      <fieldset className="segments">
        <legend>유형</legend>
        {TYPES.map((t) => (
          <label key={t.id}>
            <input type="radio" name="type" checked={typeId === t.id} onChange={() => chooseType(t.id)} />
            <span>{t.name}</span>
          </label>
        ))}
      </fieldset>
      <label>
        날짜
        <input type="date" required min={today()} value={date} onChange={(e) => setDate(e.target.value)} />
      </label>
      <fieldset>
        <legend>
          시간 <strong>{formatHours(range[0], range[1])}</strong> ({range[1] - range[0]}시간)
        </legend>
        <div className="hours">
          {Array.from({ length: 8 }, (_, i) => i + 9).map((h) => (
            <button
              key={h}
              type="button"
              disabled={typeId === 1}
              aria-pressed={h >= range[0] && h < range[1]}
              aria-label={`${h}시부터 ${h + 1}시`}
              onClick={() => chooseHour(h)}
            >
              {h}
            </button>
          ))}
        </div>
        <p className="hint">
          {typeId === 1 && '연차는 하루 전체를 사용합니다.'}
          {typeId === 2 && '오전이나 오후 칸을 누르세요.'}
          {typeId === 3 && (anchor === null ? '시작할 시간을 누르세요.' : '끝나는 시간 칸을 누르세요. 1시간이면 그대로 두세요.')}
        </p>
      </fieldset>
      <label>
        사유
        <textarea required rows={3} maxLength={200} value={reason} onChange={(e) => setReason(e.target.value)} />
      </label>
      {error && (
        <p className="error" role="alert">
          {error}
        </p>
      )}
      <button type="submit" className="primary" disabled={busy}>
        휴가 신청
      </button>
    </form>
  )
}
