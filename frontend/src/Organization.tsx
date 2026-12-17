import { useState } from 'react'
import { api } from './api'
import type { EmployeeBalance } from './api'
import { thisYear, today } from './format'
import { Dialog, useLoad, useNotify } from './ui'

const emptyEmployee = () => ({ name: '', departmentId: '', hireDate: today(), password: '' })

/** 부서·직원 등록과 부서 이동 */
export default function Organization() {
  const notify = useNotify()
  const departments = useLoad(() => api.departments(), [])
  const [filter, setFilter] = useState('')
  const employees = useLoad(() => api.employees(thisYear, filter), [filter])
  const [open, setOpen] = useState<'department' | 'employee' | null>(null)
  const [moving, setMoving] = useState<EmployeeBalance | null>(null)
  const [departmentName, setDepartmentName] = useState('')
  const [form, setForm] = useState(emptyEmployee)
  const [target, setTarget] = useState('')
  const list = departments.data ?? []
  const set = (key: keyof ReturnType<typeof emptyEmployee>) => (e: { target: { value: string } }) =>
    setForm((f) => ({ ...f, [key]: e.target.value }))

  function reload() {
    departments.reload()
    employees.reload()
  }

  return (
    <section className="sheet">
      <div className="section-head">
        <h1>부서와 직원</h1>
        <button
          type="button"
          onClick={() => {
            setDepartmentName('')
            setOpen('department')
          }}
        >
          부서 등록
        </button>
        <button
          type="button"
          className="primary"
          onClick={() => {
            setForm(emptyEmployee())
            setOpen('employee')
          }}
        >
          직원 등록
        </button>
      </div>
      {departments.error && <p className="error">{departments.error}</p>}
      <div className="departments" role="group" aria-label="부서별 보기">
        <button type="button" aria-pressed={filter === ''} onClick={() => setFilter('')}>
          전체 <strong>{list.reduce((n, d) => n + d.employees, 0)}명</strong>
        </button>
        {list.map((d) => (
          <button
            key={d.departmentId}
            type="button"
            aria-pressed={filter === String(d.departmentId)}
            onClick={() => setFilter(String(d.departmentId))}
          >
            {d.name} <strong>{d.employees}명</strong>
          </button>
        ))}
      </div>
      {employees.error && <p className="error">{employees.error}</p>}
      {employees.data?.length === 0 ? (
        <p className="empty">이 부서에 직원이 없습니다. 직원을 등록하거나 다른 부서에서 옮겨 주세요.</p>
      ) : (
        <div className="scroll">
          <table>
            <thead>
              <tr>
                <th>사번</th>
                <th>이름</th>
                <th>부서</th>
                <th>입사일</th>
                <th>
                  <span className="sr">작업</span>
                </th>
              </tr>
            </thead>
            <tbody>
              {employees.data?.map((e) => (
                <tr key={e.employeeId}>
                  <td>{e.employeeId}</td>
                  <td>{e.name}</td>
                  <td>{e.department}</td>
                  <td>{e.hireDate}</td>
                  <td className="row-actions">
                    <button
                      type="button"
                      onClick={() => {
                        setTarget('')
                        setMoving(e)
                      }}
                    >
                      부서 이동
                    </button>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}

      {open === 'department' && (
        <Dialog
          title="부서 등록"
          confirm="부서 등록"
          onClose={() => setOpen(null)}
          onConfirm={async () => {
            await api.addDepartment(departmentName)
            notify({ kind: 'ok', text: `${departmentName.trim()} 부서를 등록했습니다.` })
            reload()
          }}
        >
          <label>
            부서 이름
            <input required maxLength={100} value={departmentName} onChange={(e) => setDepartmentName(e.target.value)} />
          </label>
        </Dialog>
      )}
      {open === 'employee' && (
        <Dialog
          title="직원 등록"
          confirm="직원 등록"
          onClose={() => setOpen(null)}
          onConfirm={async () => {
            const { employeeId } = await api.addEmployee({ ...form, departmentId: Number(form.departmentId) })
            notify({ kind: 'ok', text: `${form.name.trim()} 직원을 등록했습니다. 사번은 ${employeeId}입니다.` })
            reload()
          }}
        >
          <label>
            이름
            <input required maxLength={100} value={form.name} onChange={set('name')} />
          </label>
          <label>
            부서
            <select required value={form.departmentId} onChange={set('departmentId')}>
              <option value="">선택하세요</option>
              {list.map((d) => (
                <option key={d.departmentId} value={d.departmentId}>
                  {d.name}
                </option>
              ))}
            </select>
          </label>
          <label>
            입사일
            <input type="date" required value={form.hireDate} onChange={set('hireDate')} />
          </label>
          <label>
            초기 비밀번호
            <input
              type="password"
              autoComplete="new-password"
              required
              minLength={8}
              value={form.password}
              onChange={set('password')}
            />
            <span className="hint">8자 이상으로 정하고 직원에게 전달하세요.</span>
          </label>
        </Dialog>
      )}
      {moving && (
        <Dialog
          title={`${moving.name}의 부서를 옮길까요?`}
          confirm="부서 이동"
          onClose={() => setMoving(null)}
          onConfirm={async () => {
            await api.move(moving.employeeId, Number(target))
            const name = list.find((d) => d.departmentId === Number(target))?.name
            notify({ kind: 'ok', text: `부서를 옮겼습니다. ${moving.name}의 새 부서는 ${name}입니다.` })
            reload()
          }}
        >
          <p>지금 부서는 {moving.department}입니다. 지난 휴가 통계는 예전 부서에 그대로 남습니다.</p>
          <label>
            옮길 부서
            <select required value={target} onChange={(e) => setTarget(e.target.value)}>
              <option value="">선택하세요</option>
              {list
                .filter((d) => d.name !== moving.department)
                .map((d) => (
                  <option key={d.departmentId} value={d.departmentId}>
                    {d.name}
                  </option>
                ))}
            </select>
          </label>
        </Dialog>
      )}
    </section>
  )
}
