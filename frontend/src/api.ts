export type Role = 'EMPLOYEE' | 'ADMIN'
export type Status = 'PENDING' | 'APPROVED' | 'REJECTED' | 'CANCELLED'

export interface User {
  employeeId: number
  name: string
  role: Role
  departmentId: number
  demo: boolean
}

export interface Settlement {
  carryHours: number
  paidHours: number
  hourlyRate: number
  amount: number
  settledAt: string
}

export interface Balance {
  employeeId: number
  year: number
  granted: number | null
  carried: number | null
  remaining: number | null
  closed: boolean
  settlement: Settlement | null
}

export interface LeaveRequest {
  requestId: number
  employeeId: number
  employeeName: string
  department: string
  leaveType: string
  leaveDate: string
  startHour: number
  endHour: number
  reason: string
  status: Status
  createdAt: string
}

export interface Page<T> {
  items: T[]
  total: number
  page: number
  size: number
}

export interface History {
  action: Status
  actedAt: string
  note: string
  actor: string
}

export interface EmployeeBalance {
  employeeId: number
  name: string
  hireDate: string
  department: string
  granted: number | null
  carried: number | null
  remaining: number | null
  closed: boolean | null
}

export interface Department {
  departmentId: number
  name: string
  employees: number
}

export interface Statistics {
  year: number
  usage: { department: string; month: number; usedHours: number }[]
  actions: { department: string; month: number; action: Status; count: number }[]
}

export class ApiError extends Error {
  constructor(
    readonly status: number,
    message: string,
  ) {
    super(message)
  }
}

async function call<T>(method: string, path: string, body?: unknown, headers: Record<string, string> = {}): Promise<T> {
  let res: Response
  try {
    res = await fetch(`/api${path}`, {
      method,
      headers: body === undefined ? headers : { 'Content-Type': 'application/json', ...headers },
      body: body === undefined ? undefined : JSON.stringify(body),
    })
  } catch {
    throw new ApiError(0, '서버에 연결할 수 없습니다. 백엔드가 켜져 있는지 확인해 주세요.')
  }
  const data = await res.json().catch(() => null)
  if (!res.ok) {
    throw new ApiError(res.status, data?.message ?? '서버에 연결할 수 없습니다. 백엔드가 켜져 있는지 확인해 주세요.')
  }
  return data as T
}

type Params = Record<string, string | number | null | undefined>

function query(params: Params) {
  const q = new URLSearchParams()
  for (const [k, v] of Object.entries(params)) if (v !== null && v !== undefined && v !== '') q.set(k, String(v))
  return q.toString()
}

export const api = {
  me: () => call<User>('GET', '/me'),
  login: (employeeId: number, password: string) => call<User>('POST', '/login', { employeeId, password }),
  logout: () => call('POST', '/logout'),
  balance: (employeeId: number, year: number) => call<Balance>('GET', `/balances/${employeeId}?${query({ year })}`),
  apply: (body: { typeId: number; date: string; start: number; end: number; reason: string }) =>
    call<{ requestId: number }>('POST', '/requests', body),
  search: (params: Params) => call<Page<LeaveRequest>>('GET', `/requests?${query(params)}`),
  approve: (id: number, demoFail = false) =>
    call('POST', `/requests/${id}/approve`, undefined, demoFail ? { 'X-Demo-Fail': 'true' } : {}),
  reject: (id: number, note: string) => call('POST', `/requests/${id}/reject`, { note }),
  cancel: (id: number) => call('POST', `/requests/${id}/cancel`),
  history: (id: number) => call<History[]>('GET', `/requests/${id}/history`),
  employees: (year: number, departmentId?: string) =>
    call<EmployeeBalance[]>('GET', `/employees?${query({ year, departmentId })}`),
  grant: (id: number, year: number, hours: number | null) =>
    call<{ grantedHours: number }>('POST', `/employees/${id}/grant`, { year, hours }),
  settle: (id: number, year: number, carryHours: number, hourlyRate: number) =>
    call<Settlement>('POST', `/employees/${id}/settle`, { year, carryHours, hourlyRate }),
  departments: () => call<Department[]>('GET', '/departments'),
  addDepartment: (name: string) => call<{ departmentId: number }>('POST', '/departments', { name }),
  addEmployee: (body: { name: string; departmentId: number; hireDate: string; password: string }) =>
    call<{ employeeId: number }>('POST', '/employees', body),
  move: (id: number, departmentId: number) => call('POST', `/employees/${id}/move`, { departmentId }),
  statistics: (year: number) => call<Statistics>('GET', `/statistics?${query({ year })}`),
}
