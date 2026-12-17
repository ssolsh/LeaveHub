#!/bin/bash
# 잔여를 차감한 뒤 이력을 저장하기 전에 오류를 일으켜 전체 롤백을 확인한다 (SC-06, TEST-05)
# 백엔드를 LEAVEHUB_DEMO=true로 실행해야 한다.
set -e
. "$(dirname "$0")/common.sh"
ID=$(request_id 'SC-06 롤백 대상')
show() {
  sql "SELECT r.request_id AS 신청, r.status AS 상태, b.remaining AS 잔여,
              (SELECT COUNT(*) FROM leave_history h WHERE h.request_id=r.request_id) AS 이력
       FROM leave_request r JOIN leave_balance b USING (employee_id, leave_year) WHERE r.request_id=$ID"
}
login 9001
if ! get 9001 /me | grep -q '"demo":true'; then
  echo "시연 모드가 아닙니다. 백엔드를 LEAVEHUB_DEMO=true ./gradlew bootRun 으로 다시 실행하세요." >&2
  exit 1
fi
title "실행 전"; show
title "승인 도중 강제 오류"
post 9001 "/requests/$ID/approve" '{}' 'X-Demo-Fail: true'
title "실행 후: 실행 전과 같아야 한다"; show
