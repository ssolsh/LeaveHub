-- 인덱스 적용 전후 비교. 응용 프로그램이 실제로 실행하는 QRY-10, QRY-29, QRY-15에 값을 넣어 측정한다.
-- 신청과 이력을 10만 건씩 임시로 넣고 끝나면 ROLLBACK하므로 데이터는 남지 않는다.
-- 실행: psql -v ON_ERROR_STOP=1 -d leavehub -f perf.sql   (백엔드를 끄고 실행)
BEGIN;
-- 승인 규칙과 부딪히지 않도록 임시 신청은 반려·취소 상태로 넣는다.
WITH added AS (
    INSERT INTO leave_request(employee_id,department_id,type_id,leave_year,leave_date,start_hour,end_hour,reason,status,created_at)
    SELECT b.employee_id, b.department_id, 3, b.leave_year, d, 9+g%7, 10+g%7, '성능 측정',
           CASE WHEN g%4=0 THEN 'CANCELLED' ELSE 'REJECTED' END, d - 10
    FROM generate_series(1,100000) g
    CROSS JOIN LATERAL (SELECT DATE '2025-01-01' + (g*7919 % 700) AS d0) x
    CROSS JOIN LATERAL (SELECT CASE WHEN EXTRACT(ISODOW FROM d0)>5 THEN d0+2 ELSE d0 END AS d) y
    JOIN LATERAL (SELECT employee_id, leave_year, e.department_id FROM leave_balance JOIN employee e USING (employee_id)
                  WHERE leave_year=EXTRACT(YEAR FROM d) ORDER BY employee_id OFFSET g%28 LIMIT 1) b ON TRUE
    RETURNING request_id, status, leave_date
)
INSERT INTO leave_history(request_id,actor_id,action,acted_at,note)
SELECT request_id, 9001, status, leave_date - 7, '성능 측정' FROM added;
ANALYZE leave_request;
ANALYZE leave_history;

PREPARE q10 AS SELECT h, COUNT(DISTINCT r.employee_id) AS absent, (SELECT COUNT(*) FROM employee WHERE department_id=1 AND role='EMPLOYEE') AS total FROM generate_series(9,12) h LEFT JOIN (leave_request r JOIN employee e ON e.employee_id=r.employee_id AND e.department_id=1 AND e.role='EMPLOYEE') ON r.leave_date='2026-12-29' AND r.status='APPROVED' AND r.start_hour<=h AND r.end_hour>h GROUP BY h;
PREPARE q29 AS SELECT EXISTS(SELECT 1 FROM leave_request WHERE employee_id=2003 AND leave_date='2026-12-29' AND status IN ('PENDING','APPROVED') AND start_hour<13 AND end_hour>9);
PREPARE q15 AS SELECT r.*,e.name,d.name AS department,t.name AS leave_type,COUNT(*) OVER() AS total_count FROM leave_request r JOIN employee e ON e.employee_id=r.employee_id JOIN department d ON d.department_id=r.department_id JOIN leave_type t USING(type_id) WHERE (CAST(2003 AS bigint) IS NULL OR r.employee_id=2003) AND (CAST(NULL AS bigint) IS NULL OR r.department_id=NULL) AND (CAST(NULL AS bigint) IS NULL OR r.type_id=NULL) AND (CAST(NULL AS text) IS NULL OR r.status=NULL) AND r.leave_date BETWEEN '2026-06-01' AND '2026-06-30' ORDER BY CASE WHEN CAST('desc' AS text)='asc' THEN r.leave_date END,r.leave_date DESC,r.request_id DESC LIMIT 10 OFFSET 0;

\echo '== [적용 후] QRY-10 승인 시 시간별 근무 인원 =='
EXPLAIN (ANALYZE, BUFFERS) EXECUTE q10;
\echo '== [적용 후] QRY-29 신청 시 일정 중복 =='
EXPLAIN (ANALYZE, BUFFERS) EXECUTE q29;
\echo '== [적용 후] QRY-15 직원 1명의 한 달 신청 검색 =='
EXPLAIN (ANALYZE, BUFFERS) EXECUTE q15;

-- 배제 제약조건도 인덱스를 만들기 때문에, 적용 전 상태를 만들려면 함께 없앤다.
ALTER TABLE leave_request DROP CONSTRAINT ex_request_overlap;
DROP INDEX idx_request_date_status, idx_request_employee_date;

\echo '== [적용 전] QRY-10 승인 시 시간별 근무 인원 =='
EXPLAIN (ANALYZE, BUFFERS) EXECUTE q10;
\echo '== [적용 전] QRY-29 신청 시 일정 중복 =='
EXPLAIN (ANALYZE, BUFFERS) EXECUTE q29;
\echo '== [적용 전] QRY-15 직원 1명의 한 달 신청 검색 =='
EXPLAIN (ANALYZE, BUFFERS) EXECUTE q15;
ROLLBACK;
DEALLOCATE ALL;
ANALYZE leave_request;
ANALYZE leave_history;
