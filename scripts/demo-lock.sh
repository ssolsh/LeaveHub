#!/bin/bash
# 다른 트랜잭션이 부서 행을 8초 동안 잡고 있을 때, 5초 뒤 대기를 멈추고 롤백하는지 확인한다 (SC-06, TEST-23)
set -e
. "$(dirname "$0")/common.sh"
ID=$(request_id 'SC-06 롤백 대상')
login 9001
title "다른 트랜잭션이 개발팀 행을 8초 동안 잠금"
psql -X -q -d "$DB" -c "BEGIN; SELECT department_id FROM department WHERE department_id=1 FOR UPDATE; SELECT pg_sleep(8); ROLLBACK;" > /dev/null &
sleep 1
title "그동안 신청 $ID 승인 요청"
START=$(date +%s)
post 9001 "/requests/$ID/approve"
echo "$(($(date +%s) - START))초 뒤 응답"
value "SELECT '상태: '||status FROM leave_request WHERE request_id=$ID"
wait
title "잠금이 풀린 뒤 다시 승인"
post 9001 "/requests/$ID/approve"
value "SELECT '상태: '||status FROM leave_request WHERE request_id=$ID"
