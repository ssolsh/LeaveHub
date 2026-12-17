import type { Status } from './api'

export const STATUS_LABEL: Record<Status, string> = {
  PENDING: '대기',
  APPROVED: '승인',
  REJECTED: '반려',
  CANCELLED: '취소',
}

// seed.sql의 leave_type과 같은 번호
export const TYPES = [
  { id: 1, name: '연차' },
  { id: 2, name: '반차' },
  { id: 3, name: '시간휴가' },
]

const pad = (n: number) => String(n).padStart(2, '0')

export function today() {
  const d = new Date()
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`
}

export const thisYear = new Date().getFullYear()
export const YEARS = [thisYear - 1, thisYear, thisYear + 1]

export function formatDate(iso: string) {
  const [y, m, d] = iso.split('-').map(Number)
  const day = '일월화수목금토'[new Date(y, m - 1, d).getDay()]
  return `${y}. ${m}. ${d}. (${day})`
}

export const formatTime = (iso: string) => iso.slice(0, 16).replace('T', ' ')
export const formatHours = (s: number, e: number) => `${pad(s)}~${pad(e)}시`
export const won = (n: number) => `${n.toLocaleString('ko-KR')}원`

/** 시간을 "2일 4시간"처럼 표시 */
export function days(hours: number) {
  const d = Math.floor(hours / 8)
  const h = hours % 8
  if (d && h) return `${d}일 ${h}시간`
  return d ? `${d}일` : `${h}시간`
}
