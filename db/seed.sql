-- LeaveHub 초기 데이터 v2 (모두 가상 데이터, 실행할 때마다 같은 결과)
-- 실행: schema.sql 실행 직후 psql -v ON_ERROR_STOP=1 -d leavehub -f seed.sql
-- 시연용 비밀번호: 전 계정 leave1234 (DB에는 BCrypt 해시만 저장)
-- 계정: 관리자 9001, 9002 / 개발팀 1001~1009 / 영업팀 2001~2012 / 지원팀 3001~3006 / 인사팀 4001~4003
BEGIN;

INSERT INTO department(department_id, name) VALUES (1,'개발팀'),(2,'영업팀'),(3,'지원팀'),(4,'인사팀');
INSERT INTO leave_type(type_id, name) VALUES (1,'연차'),(2,'반차'),(3,'시간휴가');

INSERT INTO employee(employee_id, department_id, name, role, password_hash, hire_date)
SELECT d*1000+n, d, dn||' 직원'||lpad(n::text,2,'0'), 'EMPLOYEE', '$2a$10$ozJD73jprc5jNuWdWmIzH.sZjmSiykPboZ2BCE1mTuU8Uk7U32gC6',
       CASE WHEN d*1000+n IN (1001,1006,1007,1008,1009,2001) THEN DATE '2023-03-02'  -- 시연 직원: 2025·2026년 모두 15일
            WHEN d*1000+n = 3006 THEN DATE '2026-03-02'                              -- 근속 1년 미만, 부여 전
            WHEN d*1000+n = 4001 THEN DATE '2004-03-02'                              -- 상한 25일
            WHEN d*1000+n = 4002 THEN DATE '2017-03-02'
            ELSE make_date(2003 + (n*7 + d*3) % 20, 1 + n % 12, 2) END
FROM (VALUES (1,'개발',9),(2,'영업',12),(3,'지원',6),(4,'인사',3)) v(d,dn,cnt), generate_series(1,cnt) n;
INSERT INTO employee(employee_id, department_id, name, role, password_hash, hire_date) VALUES
 (9001,4,'관리자A','ADMIN','$2a$10$ozJD73jprc5jNuWdWmIzH.sZjmSiykPboZ2BCE1mTuU8Uk7U32gC6','2015-03-02'),
 (9002,4,'관리자B','ADMIN','$2a$10$ozJD73jprc5jNuWdWmIzH.sZjmSiykPboZ2BCE1mTuU8Uk7U32gC6','2016-03-02');

-- 2025~2027년 공휴일(대체·임시공휴일 포함). 다음 연도 공휴일은 신청을 받기 전에 추가한다.
INSERT INTO holiday(holiday_date, name) VALUES
 ('2025-01-01','신정'),
 ('2025-01-27','임시공휴일'),
 ('2025-01-28','설날 연휴'),
 ('2025-01-29','설날'),
 ('2025-01-30','설날 연휴'),
 ('2025-03-01','삼일절'),
 ('2025-03-03','대체공휴일(삼일절)'),
 ('2025-05-05','어린이날·부처님오신날'),
 ('2025-05-06','대체공휴일(부처님오신날)'),
 ('2025-06-03','대통령선거일'),
 ('2025-06-06','현충일'),
 ('2025-08-15','광복절'),
 ('2025-10-03','개천절'),
 ('2025-10-05','추석 연휴'),
 ('2025-10-06','추석'),
 ('2025-10-07','추석 연휴'),
 ('2025-10-08','대체공휴일(추석)'),
 ('2025-10-09','한글날'),
 ('2025-12-25','성탄절'),
 ('2026-01-01','신정'),
 ('2026-02-16','설날 연휴'),
 ('2026-02-17','설날'),
 ('2026-02-18','설날 연휴'),
 ('2026-03-01','삼일절'),
 ('2026-03-02','대체공휴일(삼일절)'),
 ('2026-05-01','노동절'),
 ('2026-05-05','어린이날'),
 ('2026-05-24','부처님오신날'),
 ('2026-05-25','대체공휴일(부처님오신날)'),
 ('2026-06-03','지방선거일'),
 ('2026-06-06','현충일'),
 ('2026-07-17','제헌절'),
 ('2026-08-15','광복절'),
 ('2026-08-17','대체공휴일(광복절)'),
 ('2026-09-24','추석 연휴'),
 ('2026-09-25','추석'),
 ('2026-09-26','추석 연휴'),
 ('2026-10-03','개천절'),
 ('2026-10-05','대체공휴일(개천절)'),
 ('2026-10-09','한글날'),
 ('2026-12-25','성탄절'),
 ('2027-01-01','신정'),
 ('2027-02-06','설날 연휴'),
 ('2027-02-07','설날'),
 ('2027-02-08','설날 연휴'),
 ('2027-02-09','대체공휴일(설날)'),
 ('2027-03-01','삼일절'),
 ('2027-05-01','노동절'),
 ('2027-05-03','대체공휴일(노동절)'),
 ('2027-05-05','어린이날'),
 ('2027-05-13','부처님오신날'),
 ('2027-06-06','현충일'),
 ('2027-07-17','제헌절'),
 ('2027-07-19','대체공휴일(제헌절)'),
 ('2027-08-15','광복절'),
 ('2027-08-16','대체공휴일(광복절)'),
 ('2027-09-14','추석 연휴'),
 ('2027-09-15','추석'),
 ('2027-09-16','추석 연휴'),
 ('2027-10-03','개천절'),
 ('2027-10-04','대체공휴일(개천절)'),
 ('2027-10-09','한글날'),
 ('2027-10-11','대체공휴일(한글날)'),
 ('2027-12-25','성탄절'),
 ('2027-12-27','대체공휴일(성탄절)');

-- 근속연수별 연차(시간): 해당 연도 1월 1일 기준 만 1년 이상 15일, 이후 2년마다 1일 가산, 최대 25일
CREATE FUNCTION pg_temp.auto_hours(p_emp BIGINT, p_year INT) RETURNS INT LANGUAGE sql AS $$
    SELECT CASE WHEN y >= 1 THEN LEAST(15 + (y-1)/2, 25) * 8 ELSE 0 END
    FROM (SELECT EXTRACT(YEAR FROM AGE(make_date(p_year,1,1), hire_date))::int AS y
          FROM employee WHERE employee_id = p_emp) t
$$;

-- 승인 규칙(요일·중복·잔여·부서 최소 근무 인원)을 지키며 처리 완료된 신청을 넣는 임시 함수
CREATE FUNCTION pg_temp.add_leave(p_emp BIGINT, p_date DATE, p_s INT, p_e INT, p_status TEXT, p_reason TEXT)
RETURNS BOOLEAN LANGUAGE plpgsql AS $$
DECLARE v_dept BIGINT; v_id BIGINT; v_year INT := EXTRACT(YEAR FROM p_date); v_h INT := p_e - p_s;
BEGIN
    IF EXTRACT(ISODOW FROM p_date) > 5 OR EXISTS (SELECT 1 FROM holiday WHERE holiday_date = p_date)
        THEN RETURN FALSE; END IF;
    SELECT department_id INTO v_dept FROM employee WHERE employee_id = p_emp;
    IF EXISTS (SELECT 1 FROM leave_request WHERE employee_id=p_emp AND leave_date=p_date
               AND start_hour < p_e AND end_hour > p_s) THEN RETURN FALSE; END IF;
    IF p_status IN ('APPROVED','CANCELLED') THEN
        IF (SELECT remaining FROM leave_balance WHERE employee_id=p_emp AND leave_year=v_year) < v_h
            THEN RETURN FALSE; END IF;
        IF EXISTS (
            SELECT 1 FROM generate_series(p_s, p_e-1) h
            WHERE (SELECT COUNT(DISTINCT r.employee_id) FROM leave_request r JOIN employee e USING(employee_id)
                   WHERE e.department_id=v_dept AND r.leave_date=p_date AND r.status='APPROVED'
                     AND r.start_hour<=h AND r.end_hour>h) + 1
                > (SELECT COUNT(*) - CEIL(COUNT(*) / 3.0) FROM employee WHERE department_id=v_dept AND role='EMPLOYEE')
        ) THEN RETURN FALSE; END IF;
    END IF;
    INSERT INTO leave_request(employee_id,department_id,type_id,leave_year,leave_date,start_hour,end_hour,reason,status,created_at)
    VALUES (p_emp, v_dept, CASE v_h WHEN 8 THEN 1 WHEN 4 THEN 2 ELSE 3 END, v_year, p_date, p_s, p_e, p_reason, p_status,
            LEAST(p_date - 10, DATE '2026-12-10') + TIME '10:00') RETURNING request_id INTO v_id;
    IF p_status = 'APPROVED' THEN
        UPDATE leave_balance SET remaining = remaining - v_h WHERE employee_id=p_emp AND leave_year=v_year;
    END IF;
    IF p_status IN ('APPROVED','CANCELLED') THEN
        INSERT INTO leave_history(request_id,actor_id,action,acted_at,note)
        VALUES (v_id, 9001 + v_id % 2, 'APPROVED', LEAST(p_date - 7, DATE '2026-12-11') + TIME '14:00', '승인');
    END IF;
    IF p_status = 'CANCELLED' THEN
        INSERT INTO leave_history(request_id,actor_id,action,acted_at,note)
        VALUES (v_id, 9001 + v_id % 2, 'CANCELLED', p_date - 3 + TIME '11:00', '일정 변경으로 취소');
    ELSIF p_status = 'REJECTED' THEN
        INSERT INTO leave_history(request_id,actor_id,action,acted_at,note)
        VALUES (v_id, 9001 + v_id % 2, 'REJECTED', LEAST(p_date - 7, DATE '2026-12-11') + TIME '14:00', '업무 일정으로 반려');
    END IF;
    RETURN TRUE;
END $$;

DO $$
DECLARE
    e RECORD; y INT; i INT; k INT; d DATE; s INT; t INT; st TEXT; target INT; cnt INT; rem INT; c INT; g INT;
BEGIN
    FOR y IN 2025..2026 LOOP
        FOR e IN SELECT employee_id FROM employee WHERE role='EMPLOYEE' AND employee_id <> 3006 ORDER BY employee_id LOOP
            -- 1007은 2026년 행이 없는 상태에서 정산·부여(SC-04)를 시연한다.
            CONTINUE WHEN y = 2026 AND e.employee_id = 1007;
            g := pg_temp.auto_hours(e.employee_id, y);
            INSERT INTO leave_balance(employee_id,leave_year,granted,carried,remaining)
            VALUES (e.employee_id, y, g, 0, g)
            ON CONFLICT (employee_id,leave_year) DO UPDATE SET granted=g, remaining=leave_balance.remaining+g;

            -- 시연 직원: 하루 연차만 사용해 잔여를 정해진 값으로 맞춘다.
            target := CASE WHEN y=2025 AND e.employee_id=1007 THEN 40
                           WHEN y=2025 AND e.employee_id IN (1001,1006,2001) THEN 0
                           WHEN y=2026 AND e.employee_id=1001 THEN 24
                           WHEN y=2026 AND e.employee_id=1006 THEN 8
                           WHEN y=2026 AND e.employee_id=2001 THEN 16 END;
            IF target IS NOT NULL THEN
                d := make_date(y,1,10) + (e.employee_id % 7)::int;
                WHILE (SELECT remaining FROM leave_balance WHERE employee_id=e.employee_id AND leave_year=y) > target LOOP
                    IF pg_temp.add_leave(e.employee_id, d, 9, 17, 'APPROVED', '개인 휴가') THEN d := d + 19;
                    ELSE d := d + 1; END IF;
                END LOOP;
                CONTINUE;
            END IF;

            -- 일반 직원: 연 20건, 12월 중순 이전
            FOR i IN 1..20 LOOP
                k := (e.employee_id*31 + i*17 + y*7) % 1000;
                d := make_date(y,1,12) + i*16 + k % 11;
                CASE WHEN k%5=0 THEN s:=9; t:=17;
                     WHEN k%5<=2 THEN s:=CASE WHEN k%2=0 THEN 9 ELSE 13 END; t:=s+4;
                     ELSE s:=9+k%6; t:=s+1+k%2; END CASE;
                st := CASE WHEN k%10=3 THEN 'REJECTED' WHEN k%10=7 THEN 'CANCELLED' ELSE 'APPROVED' END;
                FOR c IN 0..6 LOOP
                    EXIT WHEN pg_temp.add_leave(e.employee_id, d+c, s, t, st,
                              (ARRAY['개인 사정','병원 방문','가족 행사','휴식'])[1+k%4]);
                END LOOP;
            END LOOP;
        END LOOP;

        -- 2025년 정산: 최대 24h 이월, 나머지는 수당. 1007(SC-04)·1008(SC-08)은 미정산으로 남긴다.
        IF y = 2025 THEN
            FOR e IN SELECT employee_id, remaining FROM leave_balance
                     WHERE leave_year=2025 AND employee_id NOT IN (1007,1008) ORDER BY employee_id LOOP
                rem := e.remaining; c := LEAST(rem, 24);
                INSERT INTO leave_settlement VALUES (e.employee_id,2025,9001,c,rem-c,10000,TIMESTAMP '2026-01-05 10:00');
                INSERT INTO leave_balance VALUES (e.employee_id,2026,0,c,c,FALSE);
                UPDATE leave_balance SET remaining=0, closed=TRUE WHERE employee_id=e.employee_id AND leave_year=2025;
            END LOOP;
        END IF;
    END LOOP;

    -- SC-02: 개발팀 9명(최소 근무 3명), 12/29 오전에 이미 5명 휴가
    FOREACH i IN ARRAY ARRAY[1001,1002,1003,1008,1009] LOOP
        IF NOT pg_temp.add_leave(i, DATE '2026-12-29', 9, 13, 'APPROVED', 'SC-02 기존 휴가') THEN
            RAISE EXCEPTION 'SC-02 시드 생성 실패: %', i;
        END IF;
    END LOOP;
    -- SC-01: 1001의 잔여를 16h로 맞춤
    PERFORM pg_temp.add_leave(1001, DATE '2026-11-20', 9, 13, 'APPROVED', '개인 사정');
    -- SC-03: 승인된 반차, 잔여 16h -> 12h
    PERFORM pg_temp.add_leave(2001, DATE '2026-12-28', 9, 13, 'APPROVED', 'SC-03 취소 대상');
END $$;

-- 시연용 대기 신청
INSERT INTO leave_request(employee_id,department_id,type_id,leave_year,leave_date,start_hour,end_hour,reason,status,created_at) VALUES
 (1004,1,2,2026,'2026-12-29', 9,13,'SC-02 동시 승인 A','PENDING','2026-12-14 09:00'),
 (1005,1,2,2026,'2026-12-29', 9,13,'SC-02 동시 승인 B','PENDING','2026-12-14 09:01'),
 (1006,1,1,2026,'2026-12-30', 9,17,'SC-05 동시 승인 A','PENDING','2026-12-14 09:02'),
 (1006,1,1,2026,'2026-12-31', 9,17,'SC-05 동시 승인 B','PENDING','2026-12-14 09:03'),
 (1009,1,2,2026,'2026-12-28',13,17,'SC-06 롤백 대상','PENDING','2026-12-14 09:04'),
 (2002,2,3,2026,'2026-12-28',14,16,'SC-03 반려 대상','PENDING','2026-12-14 09:05'),
 (1008,1,2,2025,'2025-12-30', 9,13,'SC-08 미결 신청','PENDING','2025-12-20 09:00');

-- 직접 지정한 ID 다음 번호부터 발급
SELECT setval(pg_get_serial_sequence('department','department_id'), 100);
SELECT setval(pg_get_serial_sequence('employee','employee_id'), 10000);
SELECT setval(pg_get_serial_sequence('leave_type','type_id'), 100);

COMMIT;
ANALYZE;
