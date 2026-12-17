#!/bin/bash
# 잘못된 입력과 권한 위반이 모두 거부되고 데이터가 바뀌지 않는지 확인한다 (SC-07)
set -e
. "$(dirname "$0")/common.sh"
login 1001
BEFORE=$(value "SELECT COUNT(*) FROM leave_request")
try() { printf '%-28s' "$1"; post 1001 /requests "$2"; }
title "직원 1001의 잘못된 신청"
try "근무시간 밖 17~18시" '{"typeId":3,"date":"2026-12-28","start":17,"end":18,"reason":"x"}'
try "반차 10~14시" '{"typeId":2,"date":"2026-12-28","start":10,"end":14,"reason":"x"}'
try "토요일" '{"typeId":3,"date":"2026-12-26","start":9,"end":10,"reason":"x"}'
try "공휴일" '{"typeId":3,"date":"2026-12-25","start":9,"end":10,"reason":"x"}'
try "지난 날짜" '{"typeId":3,"date":"2026-12-01","start":9,"end":10,"reason":"x"}'
try "기존 휴가와 겹침" '{"typeId":3,"date":"2026-12-29","start":10,"end":11,"reason":"x"}'
title "직원 1001의 권한 위반"
printf '%-28s' "다른 직원 잔여 조회"; get 1001 "/balances/1002?year=2026"
printf '%-28s' "승인 API 직접 호출"; post 1001 /requests/1/approve
printf '%-28s' "통계 조회"; get 1001 "/statistics?year=2026"
title "로그인하지 않음"
curl -s -w '  [HTTP %{http_code}]\n' "$API/me"
title "DB 제약조건 (psql에서 직접 입력)"
for q in "INSERT INTO department(name) VALUES ('개발팀')" \
         "INSERT INTO employee(department_id,name,role,password_hash,hire_date) VALUES (999,'x','EMPLOYEE','x','2020-01-01')" \
         "UPDATE leave_request SET end_hour=18 WHERE request_id=1" \
         "UPDATE leave_balance SET remaining=-1 WHERE employee_id=1001 AND leave_year=2026"; do
  psql -X -d "$DB" -c "$q" 2>&1 | head -1 || true
done
title "응용 프로그램을 거치지 않은 승인 (psql에서 직접 실행)"
printf '%s  ' "시간이 겹치는 승인"
psql -X -d "$DB" -c "INSERT INTO leave_request(employee_id,department_id,type_id,leave_year,leave_date,start_hour,end_hour,reason,status) VALUES (1001,1,3,2026,'2026-12-29',12,14,'x','APPROVED')" 2>&1 | head -1
printf '%s  ' "근무 3명 미만이 되는 승인"
psql -X -d "$DB" -c "UPDATE leave_request SET status='APPROVED' WHERE reason LIKE 'SC-02 동시 승인%'" 2>&1 | head -1
echo
echo "신청 건수: 실행 전 $BEFORE, 실행 후 $(value "SELECT COUNT(*) FROM leave_request")"
