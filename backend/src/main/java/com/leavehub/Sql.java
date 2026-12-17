package com.leavehub;

/** 명세서 Query 시트의 SQL과 같은 문장. 모든 값은 ?로 바인딩한다. */
final class Sql {
    private Sql() {}

    /** QRY-01 권한·소속 조회 */
    static final String ACTOR = """
        SELECT employee_id, role, department_id FROM employee WHERE employee_id=?""";

    /** QRY-02 잔여 조회 */
    static final String BALANCE = """
        SELECT granted, carried, remaining, closed FROM leave_balance WHERE employee_id=? AND leave_year=?""";

    /** QRY-03 부서 잠금 */
    static final String LOCK_DEPARTMENT = """
        SELECT department_id FROM department WHERE department_id=? FOR UPDATE""";

    /** QRY-04 잔여 잠금 */
    static final String LOCK_BALANCE = """
        SELECT * FROM leave_balance WHERE employee_id=? AND leave_year=? FOR UPDATE""";

    /** QRY-05 유형 조회 */
    static final String TYPE_NAME = """
        SELECT name FROM leave_type WHERE type_id=?""";

    /** QRY-06 승인 시 일정 중복 */
    static final String OVERLAP_APPROVED = """
        SELECT EXISTS(SELECT 1 FROM leave_request WHERE employee_id=? AND leave_date=? AND status='APPROVED'
        AND start_hour<? AND end_hour>?)""";

    /** QRY-07 신청 등록 */
    static final String INSERT_REQUEST = """
        INSERT INTO
        leave_request(employee_id,department_id,type_id,leave_year,leave_date,start_hour,end_hour,reason,status,created_at)
        VALUES (?,?,?,?,?,?,?,?,'PENDING',CURRENT_TIMESTAMP) RETURNING request_id""";

    /** QRY-08 신청 조회 */
    static final String REQUEST = """
        SELECT r.*,e.department_id FROM leave_request r JOIN employee e USING(employee_id) WHERE
        request_id=?""";

    /** QRY-09 신청 잠금 */
    static final String LOCK_REQUEST = """
        SELECT * FROM leave_request WHERE request_id=? FOR UPDATE""";

    /** QRY-10 시간별 근무 인원 검증 */
    static final String HOURLY_HEADCOUNT = """
        SELECT h, COUNT(DISTINCT r.employee_id) AS absent, (SELECT COUNT(*) FROM employee WHERE
        department_id=? AND role='EMPLOYEE') AS total FROM generate_series(CAST(? AS integer),CAST(? AS
        integer)-1) h LEFT JOIN (leave_request r JOIN employee e ON e.employee_id=r.employee_id AND
        e.department_id=? AND e.role='EMPLOYEE') ON r.leave_date=? AND r.status='APPROVED' AND
        r.start_hour<=h AND r.end_hour>h GROUP BY h""";

    /** QRY-11 잔여 차감 */
    static final String DEDUCT_BALANCE = """
        UPDATE leave_balance SET remaining=remaining-? WHERE employee_id=? AND leave_year=? AND NOT closed
        AND remaining>=?""";

    /** QRY-12 상태 변경 */
    static final String CHANGE_STATUS = """
        UPDATE leave_request SET status=? WHERE request_id=? AND status=?""";

    /** QRY-13 이력 저장 */
    static final String INSERT_HISTORY = """
        INSERT INTO leave_history(request_id,actor_id,action,acted_at,note) VALUES
        (?,?,?,CURRENT_TIMESTAMP,?)""";

    /** QRY-14 잔여 복구 */
    static final String RESTORE_BALANCE = """
        UPDATE leave_balance SET remaining=remaining+? WHERE employee_id=? AND leave_year=? AND NOT closed
        AND remaining+?<=granted+carried""";

    /** QRY-15 복합 검색 */
    static final String SEARCH = """
        SELECT r.*,e.name,d.name AS department,t.name AS leave_type,COUNT(*) OVER() AS total_count FROM
        leave_request r JOIN employee e ON e.employee_id=r.employee_id JOIN department d ON
        d.department_id=r.department_id JOIN leave_type t USING(type_id) WHERE (CAST(? AS bigint) IS NULL OR
        r.employee_id=?) AND (CAST(? AS bigint) IS NULL OR r.department_id=?) AND (CAST(? AS bigint) IS NULL
        OR r.type_id=?) AND (CAST(? AS text) IS NULL OR r.status=?) AND r.leave_date BETWEEN ? AND ? ORDER
        BY CASE WHEN CAST(? AS text)='asc' THEN r.leave_date END,r.leave_date DESC,r.request_id DESC LIMIT ?
        OFFSET ?""";

    /** QRY-16 사용 통계 */
    static final String USAGE_STATS = """
        SELECT d.name,EXTRACT(MONTH FROM r.leave_date) AS month,SUM(r.end_hour-r.start_hour) AS used_hours
        FROM leave_request r JOIN department d ON d.department_id=r.department_id WHERE r.leave_year=? AND
        r.status='APPROVED' GROUP BY d.name,EXTRACT(MONTH FROM r.leave_date) ORDER BY month,d.name""";

    /** QRY-17 처리 통계 */
    static final String ACTION_STATS = """
        SELECT d.name,EXTRACT(MONTH FROM h.acted_at) AS month,h.action,COUNT(*) AS cnt FROM leave_history h
        JOIN leave_request r USING(request_id) JOIN department d ON d.department_id=r.department_id WHERE
        h.acted_at>=? AND h.acted_at<? GROUP BY d.name,EXTRACT(MONTH FROM h.acted_at),h.action ORDER BY
        month,d.name,h.action""";

    /** QRY-18 연차 부여 */
    static final String INSERT_GRANT = """
        INSERT INTO leave_balance(employee_id,leave_year,granted,carried,remaining,closed) VALUES
        (?,?,?,0,?,false)""";

    /** QRY-19 정산 전 미결 확인 */
    static final String HAS_PENDING = """
        SELECT EXISTS(SELECT 1 FROM leave_request WHERE employee_id=? AND leave_year=? AND status='PENDING')""";

    /** QRY-20 정산 기록 */
    static final String INSERT_SETTLEMENT = """
        INSERT INTO
        leave_settlement(employee_id,leave_year,actor_id,carry_hours,paid_hours,hourly_rate,settled_at)
        VALUES (?,?,?,?,?,?,CURRENT_TIMESTAMP)""";

    /** QRY-21 다음 연도 이월 */
    static final String CARRY_OVER = """
        INSERT INTO leave_balance(employee_id,leave_year,granted,carried,remaining,closed) VALUES
        (?,?,0,?,?,false) ON CONFLICT(employee_id,leave_year) DO UPDATE SET
        carried=leave_balance.carried+EXCLUDED.carried,remaining=leave_balance.remaining+EXCLUDED.remaining
        WHERE NOT leave_balance.closed""";

    /** QRY-22 이전 연도 마감 */
    static final String CLOSE_YEAR = """
        UPDATE leave_balance SET remaining=0,closed=true WHERE employee_id=? AND leave_year=? AND NOT closed
        AND remaining=?""";

    /** QRY-23 이월 후 연차 부여 */
    static final String GRANT_AFTER_CARRY = """
        UPDATE leave_balance SET granted=?,remaining=remaining+? WHERE employee_id=? AND leave_year=? AND
        granted=0 AND NOT closed""";

    /** QRY-24 로그인 조회 */
    static final String LOGIN = """
        SELECT employee_id,name,role,department_id,password_hash FROM employee WHERE employee_id=?""";

    /** QRY-25 잠금 대기 제한 */
    static final String LOCK_TIMEOUT = """
        SET LOCAL lock_timeout='5s'""";

    /** QRY-26 정산 결과 조회 */
    static final String SETTLEMENT = """
        SELECT carry_hours,paid_hours,hourly_rate,paid_hours*hourly_rate AS amount,settled_at FROM
        leave_settlement WHERE employee_id=? AND leave_year=?""";

    /** QRY-27 처리 이력 조회 */
    static final String HISTORY = """
        SELECT h.action,h.acted_at,h.note,a.name AS actor FROM leave_history h JOIN employee a ON
        a.employee_id=h.actor_id WHERE h.request_id=? ORDER BY h.history_id""";

    /** QRY-28 직원별 잔여 목록 */
    static final String EMPLOYEES = """
        SELECT e.employee_id,e.name,e.hire_date,d.name AS
        department,b.granted,b.carried,b.remaining,b.closed FROM employee e JOIN department d
        USING(department_id) LEFT JOIN leave_balance b ON b.employee_id=e.employee_id AND b.leave_year=?
        WHERE e.role='EMPLOYEE' AND (CAST(? AS bigint) IS NULL OR e.department_id=?) ORDER BY e.employee_id""";

    /** QRY-29 신청 시 일정 중복 */
    static final String OVERLAP_ACTIVE = """
        SELECT EXISTS(SELECT 1 FROM leave_request WHERE employee_id=? AND leave_date=? AND status IN
        ('PENDING','APPROVED') AND start_hour<? AND end_hour>?)""";

    /** QRY-30 공휴일 확인 */
    static final String HOLIDAY = """
        SELECT name FROM holiday WHERE holiday_date=?""";

    /** QRY-31 근속연수별 연차 계산 */
    static final String TENURE_HOURS = """
        SELECT hire_date,years,CASE WHEN years>=1 THEN LEAST(15+(years-1)/2,25)*8 ELSE 0 END AS auto_hours
        FROM (SELECT hire_date,CAST(EXTRACT(YEAR FROM AGE(make_date(CAST(? AS integer),1,1),hire_date)) AS
        integer) AS years FROM employee WHERE employee_id=?) t""";

    /** QRY-32 부서 목록 */
    static final String DEPARTMENTS = """
        SELECT d.department_id,d.name,COUNT(e.employee_id) AS employees FROM department d LEFT JOIN employee
        e ON e.department_id=d.department_id AND e.role='EMPLOYEE' GROUP BY d.department_id,d.name ORDER BY
        d.department_id""";

    /** QRY-33 부서 등록 */
    static final String INSERT_DEPARTMENT = """
        INSERT INTO department(name) VALUES (?) RETURNING department_id""";

    /** QRY-34 직원 등록 */
    static final String INSERT_EMPLOYEE = """
        INSERT INTO employee(department_id,name,role,password_hash,hire_date) VALUES (?,?,'EMPLOYEE',?,?)
        RETURNING employee_id""";

    /** QRY-35 부서 이동 */
    static final String MOVE_EMPLOYEE = """
        UPDATE employee SET department_id=? WHERE employee_id=? AND department_id=?""";

    /** QRY-36 예정된 휴가 확인 */
    static final String HAS_UPCOMING = """
        SELECT EXISTS(SELECT 1 FROM leave_request WHERE employee_id=? AND leave_date>=? AND status IN
        ('PENDING','APPROVED'))""";

    /** QRY-37 부서의 최대 휴가 인원 */
    static final String MAX_ABSENT = """
        SELECT r.leave_date,h AS hour,COUNT(DISTINCT r.employee_id) AS absent FROM leave_request r JOIN
        employee e USING(employee_id) CROSS JOIN LATERAL generate_series(r.start_hour,r.end_hour-1) h WHERE
        e.department_id=? AND e.role='EMPLOYEE' AND r.status='APPROVED' AND r.leave_date>=? GROUP BY
        r.leave_date,h ORDER BY absent DESC,r.leave_date,h LIMIT 1""";

    /** QRY-38 부서 인원 조회 */
    static final String HEADCOUNT = """
        SELECT COUNT(*) FROM employee WHERE department_id=? AND role='EMPLOYEE'""";
}
