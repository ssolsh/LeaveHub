import { useState } from 'react'
import { api } from './api'
import type { EmployeeBalance, LeaveRequest, Status, User } from './api'
import { days, formatDate, formatHours, STATUS_LABEL, thisYear, today, TYPES, won, YEARS } from './format'
import { Dialog, HistoryDialog, HourBar, messageOf, Pager, StatusBadge, useLoad, useNotify } from './ui'

/** 부서 선택 상자에 쓰는 목록 */
export const useDepartments = () => useLoad(() => api.departments(), []).data ?? []

const PENDING_SIZE = 20

/** 승인 대기 */
export function Approvals({ user }: { user: User }) {
  const notify = useNotify()
  const [page, setPage] = useState(0)
  const [rejecting, setRejecting] = useState<LeaveRequest | null>(null)
  const [note, setNote] = useState('')
  const [selected, setSelected] = useState<number[]>([])
  const [busy, setBusy] = useState(false)
  const { data, error, reload } = useLoad(
    () =>
      api.search({
        status: 'PENDING',
        from: `${thisYear - 1}-01-01`,
        to: `${thisYear + 1}-12-31`,
        sort: 'asc',
        page,
        size: PENDING_SIZE,
      }),
    [page],
  )

  async function approve(r: LeaveRequest, demoFail = false) {
    setBusy(true)
    try {
      await api.approve(r.requestId, demoFail)
      notify({ kind: 'ok', text: `${r.employeeName}의 ${formatDate(r.leaveDate)} 휴가를 승인했습니다.` })
    } catch (e) {
      notify({ kind: 'error', text: messageOf(e) })
    } finally {
      setBusy(false)
      setSelected([])
      reload()
    }
  }

  /** 시연용: 선택한 신청의 승인 요청을 동시에 보낸다. */
  async function approveTogether() {
    setBusy(true)
    const results = await Promise.allSettled(selected.map((id) => api.approve(id)))
    const failed = results.flatMap((r) => (r.status === 'rejected' ? [messageOf(r.reason)] : []))
    notify({
      kind: failed.length ? 'error' : 'ok',
      text: `동시 요청 ${results.length}건 중 ${results.length - failed.length}건 승인. ${failed.join(' / ')}`,
    })
    setBusy(false)
    setSelected([])
    reload()
  }

  return (
    <section className="sheet">
      <div className="section-head">
        <h1>승인 대기</h1>
        {user.demo && (
          <button type="button" disabled={busy || selected.length < 2} onClick={approveTogether}>
            선택한 {selected.length}건 동시 승인
          </button>
        )}
      </div>
      {error && <p className="error">{error}</p>}
      {data?.items.length === 0 ? (
        <p className="empty">처리할 신청이 없습니다. 새 신청이 들어오면 여기에 표시됩니다.</p>
      ) : (
        <div className="scroll">
          <table>
            <thead>
              <tr>
                {user.demo && (
                  <th>
                    <span className="sr">선택</span>
                  </th>
                )}
                <th>날짜</th>
                <th>직원</th>
                <th>유형</th>
                <th>시간</th>
                <th>사유</th>
                <th>
                  <span className="sr">작업</span>
                </th>
              </tr>
            </thead>
            <tbody>
              {data?.items.map((r) => (
                <tr key={r.requestId}>
                  {user.demo && (
                    <td>
                      <input
                        type="checkbox"
                        aria-label={`${r.employeeName} 신청 선택`}
                        checked={selected.includes(r.requestId)}
                        onChange={(e) =>
                          setSelected((s) =>
                            e.target.checked ? [...s, r.requestId] : s.filter((id) => id !== r.requestId),
                          )
                        }
                      />
                    </td>
                  )}
                  <td>{formatDate(r.leaveDate)}</td>
                  <td>
                    {r.employeeName} <small>{r.department}</small>
                  </td>
                  <td>{r.leaveType}</td>
                  <td>
                    <HourBar start={r.startHour} end={r.endHour} /> {formatHours(r.startHour, r.endHour)}
                  </td>
                  <td className="wide">{r.reason}</td>
                  <td className="row-actions">
                    <button type="button" className="primary" disabled={busy} onClick={() => approve(r)}>
                      승인
                    </button>
                    <button
                      type="button"
                      className="danger-text"
                      disabled={busy}
                      onClick={() => {
                        setNote('')
                        setRejecting(r)
                      }}
                    >
                      반려
                    </button>
                    {user.demo && (
                      <button type="button" disabled={busy} onClick={() => approve(r, true)}>
                        오류 내며 승인
                      </button>
                    )}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
      {data && data.total > PENDING_SIZE && (
        <Pager page={page} size={PENDING_SIZE} total={data.total} onChange={setPage} />
      )}
      {rejecting && (
        <Dialog
          title={`${rejecting.employeeName}의 신청을 반려할까요?`}
          confirm="반려"
          danger
          onClose={() => setRejecting(null)}
          onConfirm={async () => {
            await api.reject(rejecting.requestId, note)
            notify({ kind: 'ok', text: `${rejecting.employeeName}의 신청을 반려했습니다.` })
            reload()
          }}
        >
          <label>
            반려 사유
            <textarea required rows={3} maxLength={200} value={note} onChange={(e) => setNote(e.target.value)} />
          </label>
        </Dialog>
      )}
    </section>
  )
}

const emptyFilter = () => ({
  employeeId: '',
  departmentId: '',
  typeId: '',
  status: '',
  from: `${thisYear}-01-01`,
  to: `${thisYear}-12-31`,
  sort: 'desc',
})
const SEARCH_SIZE = 12

/** 신청 검색 */
export function SearchRequests() {
  const departments = useDepartments()
  const notify = useNotify()
  const [filter, setFilter] = useState(emptyFilter)
  const [page, setPage] = useState(0)
  const [history, setHistory] = useState<number | null>(null)
  const [cancelling, setCancelling] = useState<LeaveRequest | null>(null)
  const { data, error, reload } = useLoad(
    () =>
      filter.from && filter.to
        ? api.search({ ...filter, page, size: SEARCH_SIZE })
        : Promise.reject(new Error('조회할 기간을 선택해 주세요.')),
    [filter, page],
  )
  const set = (key: keyof ReturnType<typeof emptyFilter>) => (e: { target: { value: string } }) => {
    setFilter((f) => ({ ...f, [key]: e.target.value }))
    setPage(0)
  }

  return (
    <section className="sheet">
      <h1>신청 검색</h1>
      <div className="filters">
        <label>
          사번
          <input
            inputMode="numeric"
            value={filter.employeeId}
            onChange={(e) => set('employeeId')({ target: { value: e.target.value.replace(/\D/g, '').slice(0, 9) } })}
          />
        </label>
        <label>
          부서
          <select value={filter.departmentId} onChange={set('departmentId')}>
            <option value="">전체</option>
            {departments.map((d) => (
              <option key={d.departmentId} value={d.departmentId}>
                {d.name}
              </option>
            ))}
          </select>
        </label>
        <label>
          유형
          <select value={filter.typeId} onChange={set('typeId')}>
            <option value="">전체</option>
            {TYPES.map((t) => (
              <option key={t.id} value={t.id}>
                {t.name}
              </option>
            ))}
          </select>
        </label>
        <label>
          상태
          <select value={filter.status} onChange={set('status')}>
            <option value="">전체</option>
            {Object.entries(STATUS_LABEL).map(([k, v]) => (
              <option key={k} value={k}>
                {v}
              </option>
            ))}
          </select>
        </label>
        <label>
          시작일
          <input type="date" value={filter.from} onChange={set('from')} />
        </label>
        <label>
          종료일
          <input type="date" value={filter.to} onChange={set('to')} />
        </label>
        <label>
          정렬
          <select value={filter.sort} onChange={set('sort')}>
            <option value="desc">최근 날짜부터</option>
            <option value="asc">이전 날짜부터</option>
          </select>
        </label>
        <button
          type="button"
          onClick={() => {
            setFilter(emptyFilter())
            setPage(0)
          }}
        >
          조건 지우기
        </button>
      </div>
      {error && <p className="error">{error}</p>}
      {data?.items.length === 0 ? (
        <p className="empty">조건에 맞는 신청이 없습니다. 기간을 넓히거나 조건을 지워 보세요.</p>
      ) : (
        <div className="scroll">
          <table>
            <thead>
              <tr>
                <th>날짜</th>
                <th>직원</th>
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
              {data?.items.map((r) => (
                <tr key={r.requestId}>
                  <td>{formatDate(r.leaveDate)}</td>
                  <td>
                    {r.employeeName} <small>{r.department}</small>
                  </td>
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
                    {r.status === 'APPROVED' && r.leaveDate > today() && (
                      <button type="button" className="danger-text" onClick={() => setCancelling(r)}>
                        승인 취소
                      </button>
                    )}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
      {data && <Pager page={page} size={SEARCH_SIZE} total={data.total} onChange={setPage} />}
      {history !== null && <HistoryDialog requestId={history} onClose={() => setHistory(null)} />}
      {cancelling && (
        <Dialog
          title="승인한 휴가를 취소할까요?"
          confirm="승인 취소"
          danger
          onClose={() => setCancelling(null)}
          onConfirm={async () => {
            await api.cancel(cancelling.requestId)
            notify({
              kind: 'ok',
              text: `휴가를 취소하고 ${cancelling.endHour - cancelling.startHour}시간을 돌려주었습니다.`,
            })
            reload()
          }}
        >
          <p>
            {cancelling.employeeName}, {formatDate(cancelling.leaveDate)}{' '}
            {formatHours(cancelling.startHour, cancelling.endHour)}
          </p>
          <p>취소하면 {cancelling.endHour - cancelling.startHour}시간이 잔여 휴가로 돌아갑니다.</p>
        </Dialog>
      )}
    </section>
  )
}

/** 직원별 연차: 부여와 정산 */
export function Employees() {
  const departments = useDepartments()
  const notify = useNotify()
  const [year, setYear] = useState(thisYear)
  const [departmentId, setDepartmentId] = useState('')
  const [granting, setGranting] = useState<EmployeeBalance | null>(null)
  const [settling, setSettling] = useState<EmployeeBalance | null>(null)
  const [hours, setHours] = useState('')
  const [carry, setCarry] = useState('0')
  const [rate, setRate] = useState('10000')
  const { data, error, reload } = useLoad(() => api.employees(year, departmentId), [year, departmentId])
  const underOneYear = (e: EmployeeBalance) => e.hireDate > `${year - 1}-01-01`
  const paid = (settling?.remaining ?? 0) - Number(carry || 0)

  return (
    <section className="sheet">
      <div className="section-head">
        <h1>직원별 연차</h1>
        <label className="inline">
          연도
          <select value={year} onChange={(e) => setYear(Number(e.target.value))}>
            {YEARS.map((y) => (
              <option key={y}>{y}</option>
            ))}
          </select>
        </label>
        <label className="inline">
          부서
          <select value={departmentId} onChange={(e) => setDepartmentId(e.target.value)}>
            <option value="">전체</option>
            {departments.map((d) => (
              <option key={d.departmentId} value={d.departmentId}>
                {d.name}
              </option>
            ))}
          </select>
        </label>
      </div>
      {error && <p className="error">{error}</p>}
      <div className="scroll">
        <table>
          <thead>
            <tr>
              <th>사번</th>
              <th>이름</th>
              <th>부서</th>
              <th>입사일</th>
              <th className="num">부여</th>
              <th className="num">이월</th>
              <th className="num">잔여</th>
              <th>상태</th>
              <th>
                <span className="sr">작업</span>
              </th>
            </tr>
          </thead>
          <tbody>
            {data?.map((e) => (
              <tr key={e.employeeId}>
                <td>{e.employeeId}</td>
                <td>{e.name}</td>
                <td>{e.department}</td>
                <td>{e.hireDate}</td>
                <td className="num">{e.granted ? `${e.granted}h` : ''}</td>
                <td className="num">{e.carried ? `${e.carried}h` : ''}</td>
                <td className="num">
                  <strong>{e.remaining === null ? '' : `${e.remaining}h`}</strong>
                </td>
                <td>{e.closed ? '정산 완료' : !e.granted ? '부여 전' : '사용 중'}</td>
                <td className="row-actions">
                  {!e.granted && !e.closed && (
                    <button
                      type="button"
                      className="primary"
                      onClick={() => {
                        setHours('')
                        setGranting(e)
                      }}
                    >
                      연차 부여
                    </button>
                  )}
                  {e.closed === false && year < thisYear && (
                    <button
                      type="button"
                      className="primary"
                      onClick={() => {
                        setCarry(String(Math.min(24, e.remaining ?? 0)))
                        setSettling(e)
                      }}
                    >
                      정산
                    </button>
                  )}
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
      {granting && (
        <Dialog
          title={`${granting.name}에게 ${year}년 연차를 부여할까요?`}
          confirm="연차 부여"
          onClose={() => setGranting(null)}
          onConfirm={async () => {
            const { grantedHours } = await api.grant(granting.employeeId, year, hours ? Number(hours) : null)
            notify({ kind: 'ok', text: `${granting.name}에게 ${days(grantedHours)}(${grantedHours}시간)을 부여했습니다.` })
            reload()
          }}
        >
          {underOneYear(granting) ? (
            <label>
              부여 시간
              <input type="number" min={1} max={88} required value={hours} onChange={(e) => setHours(e.target.value)} />
              <span className="hint">근속 1년 미만은 직접 입력합니다. 최대 88시간(11일)입니다.</span>
            </label>
          ) : (
            <p>입사일 {granting.hireDate} 기준 근속연수로 일수를 자동 계산합니다.</p>
          )}
        </Dialog>
      )}
      {settling && (
        <Dialog
          title={`${settling.name}의 ${year}년 연차를 정산할까요?`}
          confirm="정산"
          onClose={() => setSettling(null)}
          onConfirm={async () => {
            const s = await api.settle(settling.employeeId, year, Number(carry), Number(rate))
            notify({
              kind: 'ok',
              text: `${s.carryHours}시간을 이월하고 ${s.paidHours}시간을 ${won(s.amount)}으로 정산했습니다.`,
            })
            reload()
          }}
        >
          <p>
            잔여 {settling.remaining}시간. 이월하지 않은 시간은 모두 수당으로 정산하며, 정산하면 {year}년은 마감됩니다.
          </p>
          <label>
            다음 해로 이월할 시간
            <input type="number" min={0} required value={carry} onChange={(e) => setCarry(e.target.value)} />
          </label>
          <label>
            시간당 수당(원)
            <input type="number" min={0} required value={rate} onChange={(e) => setRate(e.target.value)} />
          </label>
          {paid >= 0 && (
            <p className="result">
              {paid}시간 × {won(Number(rate || 0))} = <strong>{won(paid * Number(rate || 0))}</strong>
            </p>
          )}
        </Dialog>
      )}
    </section>
  )
}

const MONTHS = Array.from({ length: 12 }, (_, i) => i + 1)

/** 월별·부서별 통계 */
export function StatisticsView() {
  const departments = useDepartments()
  const [year, setYear] = useState(thisYear)
  const { data, error } = useLoad(() => api.statistics(year), [year])
  const usage = (department: string, month: number) =>
    data?.usage.find((u) => u.department === department && u.month === month)?.usedHours ?? 0
  const actionCount = (action: Status, department: string | null, month: number) =>
    data?.actions
      .filter((a) => a.action === action && a.month === month && (department === null || a.department === department))
      .reduce((n, a) => n + a.count, 0) ?? 0
  const max = Math.max(1, ...(data?.usage.map((u) => u.usedHours) ?? []))
  const sum = (f: (m: number) => number) => MONTHS.reduce((n, m) => n + f(m), 0)
  const [department, setDepartment] = useState('')

  return (
    <section className="sheet">
      <div className="section-head">
        <h1>통계</h1>
        <label className="inline">
          연도
          <select value={year} onChange={(e) => setYear(Number(e.target.value))}>
            {YEARS.map((y) => (
              <option key={y}>{y}</option>
            ))}
          </select>
        </label>
      </div>
      {error && <p className="error">{error}</p>}
      <h2>부서별 휴가 사용 시간</h2>
      <div className="scroll">
        <table className="stats">
          <thead>
            <tr>
              <th>부서</th>
              {MONTHS.map((m) => (
                <th key={m} className="num">
                  {m}월
                </th>
              ))}
              <th className="num">합계</th>
            </tr>
          </thead>
          <tbody>
            {departments.map((d) => (
              <tr key={d.departmentId}>
                <th scope="row">{d.name}</th>
                {MONTHS.map((m) => {
                  const v = usage(d.name, m)
                  return (
                    <td key={m} className="num" style={{ background: `rgb(34 87 196 / ${(v / max) * 0.3})` }}>
                      {v || ''}
                    </td>
                  )
                })}
                <td className="num">
                  <strong>{sum((m) => usage(d.name, m)).toLocaleString('ko-KR')}</strong>
                </td>
              </tr>
            ))}
            <tr className="total">
              <th scope="row">전체</th>
              {MONTHS.map((m) => (
                <td key={m} className="num">
                  {departments.reduce((n, d) => n + usage(d.name, m), 0) || ''}
                </td>
              ))}
              <td className="num">
                <strong>
                  {departments.reduce((n, d) => n + sum((m) => usage(d.name, m)), 0).toLocaleString('ko-KR')}
                </strong>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
      <div className="section-head">
        <h2>처리 건수</h2>
        <label className="inline">
          부서
          <select value={department} onChange={(e) => setDepartment(e.target.value)}>
            <option value="">전체</option>
            {departments.map((d) => (
              <option key={d.departmentId}>{d.name}</option>
            ))}
          </select>
        </label>
      </div>
      <div className="scroll">
        <table className="stats">
          <thead>
            <tr>
              <th>처리</th>
              {MONTHS.map((m) => (
                <th key={m} className="num">
                  {m}월
                </th>
              ))}
              <th className="num">합계</th>
            </tr>
          </thead>
          <tbody>
            {(['APPROVED', 'REJECTED', 'CANCELLED'] as const).map((a) => (
              <tr key={a}>
                <th scope="row">{STATUS_LABEL[a]}</th>
                {MONTHS.map((m) => (
                  <td key={m} className="num">
                    {actionCount(a, department || null, m) || ''}
                  </td>
                ))}
                <td className="num">
                  <strong>{sum((m) => actionCount(a, department || null, m))}</strong>
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
      <p className="hint">사용 시간은 휴가 날짜, 처리 건수는 처리한 날짜를 기준으로, 신청 당시 부서에 셉니다. 빈칸은 0입니다.</p>
    </section>
  )
}
