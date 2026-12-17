#!/bin/bash
# 관리자 2명이 동시에 승인하는 상황
#   dept    : 부서 최소 근무 인원 1/3 (SC-02, TEST-02)
#   balance : 동일 직원 잔여 초과 차감 (SC-05, TEST-03)
#   same    : 같은 신청을 두 번 승인 (TEST-19)
set -e
. "$(dirname "$0")/common.sh"
case "$1" in
  dept) A=$(request_id 'SC-02 동시 승인 A'); B=$(request_id 'SC-02 동시 승인 B') ;;
  balance) A=$(request_id 'SC-05 동시 승인 A'); B=$(request_id 'SC-05 동시 승인 B') ;;
  same) A=$(request_id 'SC-06 롤백 대상'); B=$A ;;
  *) echo "사용법: $0 dept|balance|same"; exit 1 ;;
esac
show() {
  sql "SELECT r.request_id AS 신청, r.employee_id AS 직원, r.leave_date AS 날짜, r.start_hour||'~'||r.end_hour AS 시간,
              r.status AS 상태, b.remaining AS 잔여, (SELECT COUNT(*) FROM leave_history h WHERE h.request_id=r.request_id) AS 이력
       FROM leave_request r JOIN leave_balance b USING (employee_id, leave_year)
       WHERE r.request_id IN ($A,$B) ORDER BY 1"
}
login 9001
login 9002
title "실행 전"; show
title "관리자 9001과 9002가 동시에 승인"
post 9001 "/requests/$A/approve" > "$WORK/a" &
post 9002 "/requests/$B/approve" > "$WORK/b" &
wait
echo "관리자 9001 (신청 $A): $(cat "$WORK/a")"
echo "관리자 9002 (신청 $B): $(cat "$WORK/b")"
title "실행 후"; show
if [ "$1" = dept ]; then
  title "12월 29일 오전 개발팀 인원"
  sql "SELECT COUNT(DISTINCT r.employee_id) AS 휴가, 9-COUNT(DISTINCT r.employee_id) AS 근무, 3 AS 최소근무
       FROM leave_request r JOIN employee e USING (employee_id)
       WHERE e.department_id=1 AND r.leave_date='2026-12-29' AND r.start_hour=9 AND r.status='APPROVED'"
fi
