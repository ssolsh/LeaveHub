package com.leavehub;

import com.leavehub.Views.DepartmentView;
import java.sql.ResultSet;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 부서·직원 등록과 부서 이동 */
@Service
public class OrganizationService {

    private static final int MIN_PASSWORD = 8;
    private static final int MAX_PASSWORD_BYTES = 72; // BCrypt가 처리하는 최대 길이

    private record Person(String role, long departmentId) {}

    private record Absence(LocalDate date, int hour, int absent) {}

    private static final RowMapper<Person> PERSON =
            (rs, i) -> new Person(rs.getString("role"), rs.getLong("department_id"));

    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();

    public OrganizationService(JdbcTemplate jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /** FUNC-13 부서 목록 */
    public List<DepartmentView> departments(long actorId) {
        requireAdmin(actorId);
        return jdbc.query(Sql.DEPARTMENTS, (rs, i) -> new DepartmentView(rs.getLong("department_id"),
                rs.getString("name"), rs.getInt("employees")));
    }

    /** FUNC-14 부서 등록 */
    @Transactional
    public long addDepartment(long actorId, String name) {
        jdbc.execute(Sql.LOCK_TIMEOUT);
        requireAdmin(actorId);
        try {
            return jdbc.queryForObject(Sql.INSERT_DEPARTMENT, Long.class, checkName(name, "부서 이름"));
        } catch (DuplicateKeyException e) {
            throw BizException.conflict("같은 이름의 부서가 이미 있습니다.");
        }
    }

    /** FUNC-15 직원 등록. 사번은 DB가 발급한다. */
    @Transactional
    public long addEmployee(long actorId, String name, long departmentId, LocalDate hireDate, String password) {
        jdbc.execute(Sql.LOCK_TIMEOUT);
        requireAdmin(actorId);
        String employeeName = checkName(name, "이름");
        if (hireDate == null || hireDate.getYear() < 1950 || hireDate.isAfter(LocalDate.now(clock).plusYears(1))) {
            throw BizException.badRequest("입사일을 확인해 주세요.");
        }
        if (password == null || password.length() < MIN_PASSWORD
                || password.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > MAX_PASSWORD_BYTES) {
            throw BizException.badRequest("초기 비밀번호는 " + MIN_PASSWORD + "자 이상, 72바이트 이하로 입력해 주세요.");
        }
        lockDepartment(departmentId);
        return jdbc.queryForObject(Sql.INSERT_EMPLOYEE, Long.class,
                departmentId, employeeName, encoder.encode(password), hireDate);
    }

    /**
     * FUNC-16 부서 이동. 예정된 휴가가 있으면 새 부서의 인원 계산이 달라지므로 먼저 처리하게 하고,
     * 한 명이 빠진 뒤에도 기존 부서가 최소 근무 인원을 지키는지 확인한다.
     */
    @Transactional
    public void moveEmployee(long actorId, long employeeId, long departmentId) {
        jdbc.execute(Sql.LOCK_TIMEOUT);
        requireAdmin(actorId);
        Person person = person(employeeId);
        if (person == null || !"EMPLOYEE".equals(person.role())) {
            throw BizException.notFound("일반 직원을 찾을 수 없습니다.");
        }
        long from = person.departmentId();
        if (from == departmentId) {
            throw BizException.badRequest("이미 그 부서에 속해 있습니다.");
        }
        // 두 관리자가 반대 방향으로 동시에 옮겨도 교착되지 않도록 번호가 작은 부서부터 잠근다.
        lockDepartment(Math.min(from, departmentId));
        lockDepartment(Math.max(from, departmentId));

        LocalDate today = LocalDate.now(clock);
        if (Boolean.TRUE.equals(jdbc.queryForObject(Sql.HAS_UPCOMING, Boolean.class, employeeId, today))) {
            throw BizException.conflict("오늘 이후의 대기 또는 승인된 휴가가 있습니다. 먼저 처리한 뒤 옮겨 주세요.");
        }
        int left = jdbc.queryForObject(Sql.HEADCOUNT, Integer.class, from) - 1;
        int required = (left + 2) / 3;
        List<Absence> busiest = jdbc.query(Sql.MAX_ABSENT, (ResultSet rs, int i) -> new Absence(
                rs.getObject("leave_date", LocalDate.class), rs.getInt("hour"), rs.getInt("absent")), from, today);
        if (!busiest.isEmpty() && left - busiest.get(0).absent() < required) {
            Absence a = busiest.get(0);
            throw BizException.conflict("옮기면 " + a.date() + " " + a.hour() + "시에 기존 부서의 최소 근무 인원("
                    + required + "명)이 부족합니다.");
        }
        if (jdbc.update(Sql.MOVE_EMPLOYEE, departmentId, employeeId, from) != 1) {
            throw BizException.conflict("다른 관리자가 먼저 옮겼습니다. 새로고침해 주세요.");
        }
    }

    private String checkName(String name, String label) {
        if (name == null || name.isBlank() || name.strip().length() > 100) {
            throw BizException.badRequest(label + "을 1~100자로 입력해 주세요.");
        }
        return name.strip();
    }

    private void lockDepartment(long departmentId) {
        if (jdbc.queryForList(Sql.LOCK_DEPARTMENT, Long.class, departmentId).isEmpty()) {
            throw BizException.notFound("부서를 찾을 수 없습니다.");
        }
    }

    private Person person(long employeeId) {
        List<Person> found = jdbc.query(Sql.ACTOR, PERSON, employeeId);
        return found.isEmpty() ? null : found.get(0);
    }

    private void requireAdmin(long actorId) {
        Person actor = person(actorId);
        if (actor == null) {
            throw BizException.unauthorized("다시 로그인해 주세요.");
        }
        if (!"ADMIN".equals(actor.role())) {
            throw BizException.forbidden("관리자만 사용할 수 있습니다.");
        }
    }
}
