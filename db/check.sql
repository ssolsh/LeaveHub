-- 데이터 일관성 점검: 시연 전후에 실행하며 모든 violations가 0이어야 한다.
-- 실행: psql -d leavehub -f check.sql
SELECT '잔여 = 부여+이월-승인시간-정산시간' AS rule, COUNT(*) AS violations
FROM leave_balance b
LEFT JOIN (SELECT employee_id, leave_year, SUM(end_hour-start_hour) used
           FROM leave_request WHERE status='APPROVED' GROUP BY 1,2) u USING (employee_id, leave_year)
LEFT JOIN leave_settlement s USING (employee_id, leave_year)
WHERE b.remaining <> b.granted+b.carried-COALESCE(u.used,0)-COALESCE(s.carry_hours+s.paid_hours,0)
UNION ALL
SELECT '부서별 매 시각 근무 인원 >= 1/3 (오늘 이후)', COUNT(*) FROM (
    SELECT e.department_id, r.leave_date, h
    FROM leave_request r JOIN employee e USING (employee_id)
    CROSS JOIN LATERAL generate_series(r.start_hour, r.end_hour-1) h
    WHERE r.status='APPROVED' AND e.role='EMPLOYEE' AND r.leave_date >= CURRENT_DATE
    GROUP BY e.department_id, r.leave_date, h
    HAVING COUNT(DISTINCT r.employee_id) >
           (SELECT COUNT(*) - CEIL(COUNT(*) / 3.0) FROM employee x WHERE x.department_id=e.department_id AND x.role='EMPLOYEE')) v
UNION ALL
SELECT '동일 직원 승인 시간 중복 없음', COUNT(*)
FROM leave_request a JOIN leave_request b
  ON a.employee_id=b.employee_id AND a.leave_date=b.leave_date AND a.request_id<b.request_id
 AND a.start_hour<b.end_hour AND a.end_hour>b.start_hour
WHERE a.status='APPROVED' AND b.status='APPROVED'
UNION ALL
SELECT '신청 상태 = 마지막 처리 이력', COUNT(*)
FROM leave_request r LEFT JOIN LATERAL (
    SELECT action FROM leave_history WHERE request_id=r.request_id ORDER BY history_id DESC LIMIT 1) l ON TRUE
WHERE r.status <> COALESCE(l.action,'PENDING')
UNION ALL
SELECT '공휴일 승인 건 없음', COUNT(*)
FROM leave_request r JOIN holiday h ON h.holiday_date=r.leave_date WHERE r.status='APPROVED'
UNION ALL
SELECT '정산 완료 = 마감', COUNT(*)
FROM leave_balance b LEFT JOIN leave_settlement s USING (employee_id, leave_year)
WHERE b.closed <> (s.employee_id IS NOT NULL);
