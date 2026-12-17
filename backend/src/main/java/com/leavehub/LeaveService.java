package com.leavehub;

import com.leavehub.Views.ActionCount;
import com.leavehub.Views.BalanceView;
import com.leavehub.Views.EmployeeBalance;
import com.leavehub.Views.HistoryView;
import com.leavehub.Views.Page;
import com.leavehub.Views.RequestView;
import com.leavehub.Views.SearchFilter;
import com.leavehub.Views.Settlement;
import com.leavehub.Views.Statistics;
import com.leavehub.Views.Usage;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 휴가 업무 규칙과 트랜잭션.
 *
 * <p>변경 메서드 하나가 트랜잭션 하나이며, 예외가 나면 전체 롤백된다. 격리 수준은 READ COMMITTED이고,
 * 교착 상태를 피하려고 항상 부서 → 신청 → 잔여 순서로 행을 잠근다.
 */
@Service
public class LeaveService {

    private static final int DAY_HOURS = 8;
    private static final int FIRST_YEAR_MAX_HOURS = 11 * DAY_HOURS;
    private static final Set<String> STATUSES = Set.of("PENDING", "APPROVED", "REJECTED", "CANCELLED");

    private record Actor(long id, String role, long departmentId) {
        boolean admin() {
            return "ADMIN".equals(role);
        }
    }

    private record Balance(int granted, int carried, int remaining, boolean closed) {}

    private record Request(long id, long employeeId, int year, LocalDate date, int start, int end, String status) {
        int hours() {
            return end - start;
        }
    }

    private record Owner(long employeeId, long departmentId) {}

    private record Headcount(int hour, int absent, int total) {}

    private record Tenure(LocalDate hireDate, int years, int autoHours) {}

    private static final RowMapper<Balance> BALANCE = (rs, i) -> new Balance(
            rs.getInt("granted"), rs.getInt("carried"), rs.getInt("remaining"), rs.getBoolean("closed"));

    private static final RowMapper<Settlement> SETTLEMENT = (rs, i) -> new Settlement(
            rs.getInt("carry_hours"), rs.getInt("paid_hours"), rs.getBigDecimal("hourly_rate"),
            rs.getBigDecimal("amount"), rs.getObject("settled_at", LocalDateTime.class));

    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final FailurePoint failurePoint;

    public LeaveService(JdbcTemplate jdbc, Clock clock, FailurePoint failurePoint) {
        this.jdbc = jdbc;
        this.clock = clock;
        this.failurePoint = failurePoint;
    }

    // ---------------------------------------------------------------- 신청과 처리

    /** FUNC-02 휴가 신청 */
    @Transactional
    public long apply(long actorId, long typeId, LocalDate date, int start, int end, String reason) {
        limitLockWait();
        Actor actor = actor(actorId);
        if (actor.admin()) {
            throw BizException.forbidden("휴가 신청은 일반 직원만 할 수 있습니다.");
        }
        if (reason == null || reason.isBlank()) {
            throw BizException.badRequest("신청 사유를 입력해 주세요.");
        }
        if (date.isBefore(today())) {
            throw BizException.badRequest("지난 날짜에는 신청할 수 없습니다.");
        }
        if (date.getDayOfWeek() == DayOfWeek.SATURDAY || date.getDayOfWeek() == DayOfWeek.SUNDAY) {
            throw BizException.badRequest("주말에는 신청할 수 없습니다.");
        }

        int year = date.getYear();
        int hours = end - start;
        lockDepartment(actorId, actor.departmentId());
        Balance balance = lockBalance(actorId, year);
        checkHours(typeId, start, end);
        checkHoliday(date);
        checkOpen(balance, year);
        if (balance.remaining() < hours) {
            throw BizException.conflict("잔여 휴가가 부족합니다. 잔여 " + balance.remaining() + "시간, 신청 "
                    + hours + "시간");
        }
        if (exists(Sql.OVERLAP_ACTIVE, actorId, date, end, start)) {
            throw BizException.conflict("같은 시간에 이미 대기 중이거나 승인된 휴가가 있습니다.");
        }
        return jdbc.queryForObject(Sql.INSERT_REQUEST, Long.class,
                actorId, actor.departmentId(), typeId, year, date, start, end, reason.strip());
    }

    /** FUNC-03 휴가 승인 */
    @Transactional
    public void approve(long actorId, long requestId) {
        limitLockWait();
        requireAdmin(actorId);
        Owner owner = owner(requestId);
        lockDepartment(owner.employeeId(), owner.departmentId());
        Request request = lockRequest(requestId);
        requirePending(request);
        if (request.date().isBefore(today())) {
            throw BizException.conflict("휴가일이 지난 신청은 승인할 수 없습니다. 반려해 주세요.");
        }
        Balance balance = lockBalance(request.employeeId(), request.year());

        // 잠금을 얻은 뒤의 최신 상태로 모든 규칙을 다시 확인한다.
        checkOpen(balance, request.year());
        checkHoliday(request.date());
        if (exists(Sql.OVERLAP_APPROVED, request.employeeId(), request.date(), request.end(), request.start())) {
            throw BizException.conflict("같은 시간에 이미 승인된 휴가가 있습니다.");
        }
        checkHeadcount(owner.departmentId(), request);

        if (jdbc.update(Sql.DEDUCT_BALANCE, request.hours(), request.employeeId(), request.year(),
                request.hours()) != 1) {
            throw BizException.conflict("잔여 휴가가 부족해 승인할 수 없습니다. 잔여 " + balance.remaining()
                    + "시간, 신청 " + request.hours() + "시간");
        }
        failurePoint.afterDeduct();
        changeStatus(request, "APPROVED", actorId, "승인");
    }

    /** FUNC-04 휴가 반려 */
    @Transactional
    public void reject(long actorId, long requestId, String note) {
        limitLockWait();
        requireAdmin(actorId);
        if (note == null || note.isBlank()) {
            throw BizException.badRequest("반려 사유를 입력해 주세요.");
        }
        Owner owner = owner(requestId);
        lockDepartment(owner.employeeId(), owner.departmentId());
        Request request = lockRequest(requestId);
        requirePending(request);
        changeStatus(request, "REJECTED", actorId, note.strip());
    }

    /** FUNC-05 휴가 취소. 대기 건은 본인, 승인 건은 관리자가 취소한다. */
    @Transactional
    public void cancel(long actorId, long requestId) {
        limitLockWait();
        Actor actor = actor(actorId);
        Owner owner = owner(requestId);
        boolean mine = owner.employeeId() == actorId;
        if (!actor.admin() && !mine) {
            throw BizException.forbidden("본인의 신청만 취소할 수 있습니다.");
        }
        lockDepartment(owner.employeeId(), owner.departmentId());
        Request request = lockRequest(requestId);
        switch (request.status()) {
            case "PENDING" -> {
                if (!mine) {
                    throw BizException.forbidden("대기 중인 신청은 본인만 취소할 수 있습니다. 관리자는 반려를 사용해 주세요.");
                }
                changeStatus(request, "CANCELLED", actorId, "본인 취소");
            }
            case "APPROVED" -> {
                if (!actor.admin()) {
                    throw BizException.forbidden("승인된 휴가는 관리자만 취소할 수 있습니다.");
                }
                if (!request.date().isAfter(today())) {
                    throw BizException.conflict("휴가일이 되었거나 지난 휴가는 취소할 수 없습니다.");
                }
                checkOpen(lockBalance(request.employeeId(), request.year()), request.year());
                if (jdbc.update(Sql.RESTORE_BALANCE, request.hours(), request.employeeId(), request.year(),
                        request.hours()) != 1) {
                    throw BizException.conflict("잔여 휴가를 복구할 수 없습니다.");
                }
                changeStatus(request, "CANCELLED", actorId, "관리자 취소, " + request.hours() + "시간 복구");
            }
            default -> throw BizException.conflict("이미 " + label(request.status()) + "된 신청입니다.");
        }
    }

    // ---------------------------------------------------------------- 부여와 정산

    /** FUNC-08 연차 부여. 근속 1년 이상이면 자동 계산하고, 1년 미만이면 입력한 시간을 쓴다. */
    @Transactional
    public int grant(long actorId, long employeeId, int year, Integer hours) {
        limitLockWait();
        requireAdmin(actorId);
        checkYear(year);
        Actor target = targetEmployee(employeeId);
        lockDepartment(employeeId, target.departmentId());
        Balance balance = lockBalance(employeeId, year);
        Tenure tenure = jdbc.queryForObject(Sql.TENURE_HOURS, (rs, i) -> new Tenure(
                rs.getObject("hire_date", LocalDate.class), rs.getInt("years"), rs.getInt("auto_hours")),
                year, employeeId);

        if (tenure.hireDate().getYear() > year) {
            throw BizException.conflict("입사 전 연도에는 부여할 수 없습니다. 입사일 " + tenure.hireDate());
        }
        int granted;
        if (tenure.years() >= 1) {
            granted = tenure.autoHours();
        } else {
            if (hours == null || hours < 1 || hours > FIRST_YEAR_MAX_HOURS) {
                throw BizException.badRequest("근속 1년 미만은 부여 시간을 1~" + FIRST_YEAR_MAX_HOURS
                        + "시간으로 입력해 주세요.");
            }
            granted = hours;
        }

        if (balance == null) {
            jdbc.update(Sql.INSERT_GRANT, employeeId, year, granted, granted);
        } else if (jdbc.update(Sql.GRANT_AFTER_CARRY, granted, granted, employeeId, year) != 1) {
            throw BizException.conflict(year + "년 연차는 이미 부여했습니다.");
        }
        return granted;
    }

    /** FUNC-09 연말 정산. 이월분을 뺀 나머지 잔여를 모두 수당으로 정산한다. */
    @Transactional
    public Settlement settle(long actorId, long employeeId, int year, int carry, BigDecimal rate) {
        limitLockWait();
        requireAdmin(actorId);
        checkYear(year);
        if (year >= today().getYear()) {
            throw BizException.conflict(year + "년이 끝난 뒤에 정산할 수 있습니다.");
        }
        if (rate == null || rate.signum() < 0 || rate.compareTo(new BigDecimal("1000000")) > 0
                || rate.stripTrailingZeros().scale() > 2) {
            throw BizException.badRequest("시간당 수당은 0~1,000,000원으로 입력해 주세요.");
        }
        Actor target = targetEmployee(employeeId);
        lockDepartment(employeeId, target.departmentId());
        Balance balance = lockBalance(employeeId, year);
        if (balance != null && balance.closed()) {
            throw BizException.conflict(year + "년은 이미 정산했습니다.");
        }
        checkOpen(balance, year);
        if (carry < 0 || carry > balance.remaining()) {
            throw BizException.conflict("이월 시간은 0~" + balance.remaining() + "시간이어야 합니다.");
        }
        if (exists(Sql.HAS_PENDING, employeeId, year)) {
            throw BizException.conflict("대기 중인 신청이 있습니다. 먼저 반려하거나 취소해 주세요.");
        }

        jdbc.update(Sql.INSERT_SETTLEMENT, employeeId, year, actorId, carry, balance.remaining() - carry, rate);
        if (jdbc.update(Sql.CARRY_OVER, employeeId, year + 1, carry, carry) != 1
                || jdbc.update(Sql.CLOSE_YEAR, employeeId, year, balance.remaining()) != 1) {
            throw BizException.conflict("이월 또는 마감을 처리하지 못했습니다.");
        }
        return settlement(employeeId, year);
    }

    // ---------------------------------------------------------------- 조회

    /** FUNC-01 잔여와 정산 결과 */
    public BalanceView balance(long actorId, long employeeId, int year) {
        requireSelfOrAdmin(actor(actorId), employeeId);
        Balance b = first(jdbc.query(Sql.BALANCE, BALANCE, employeeId, year));
        if (b == null) {
            return new BalanceView(employeeId, year, null, null, null, false, null);
        }
        return new BalanceView(employeeId, year, b.granted(), b.carried(), b.remaining(), b.closed(),
                settlement(employeeId, year));
    }

    /** FUNC-06 검색. 직원이면 사번 조건을 본인으로 고정한다. */
    public Page<RequestView> search(long actorId, SearchFilter f) {
        Actor actor = actor(actorId);
        Long employeeId = actor.admin() ? f.employeeId() : Long.valueOf(actorId);
        Long departmentId = actor.admin() ? f.departmentId() : null;
        if (f.status() != null && !STATUSES.contains(f.status())) {
            throw BizException.badRequest("알 수 없는 상태입니다.");
        }
        if (f.from().isAfter(f.to())) {
            throw BizException.badRequest("시작일이 종료일보다 늦습니다.");
        }
        int size = Math.min(Math.max(f.size(), 1), 100);
        int page = Math.min(Math.max(f.page(), 0), 100_000);
        long[] total = {0};
        List<RequestView> items = jdbc.query(Sql.SEARCH, (rs, i) -> {
            total[0] = rs.getLong("total_count");
            return requestView(rs);
        }, employeeId, employeeId, departmentId, departmentId, f.typeId(), f.typeId(), f.status(), f.status(),
                f.from(), f.to(), "asc".equals(f.sort()) ? "asc" : "desc", size, page * size);
        return new Page<>(items, total[0], page, size);
    }

    /** FUNC-07 월별·부서별 통계 */
    public Statistics statistics(long actorId, int year) {
        requireAdmin(actorId);
        checkYear(year);
        List<Usage> usage = jdbc.query(Sql.USAGE_STATS,
                (rs, i) -> new Usage(rs.getString("name"), rs.getInt("month"), rs.getLong("used_hours")), year);
        List<ActionCount> actions = jdbc.query(Sql.ACTION_STATS,
                (rs, i) -> new ActionCount(rs.getString("name"), rs.getInt("month"), rs.getString("action"),
                        rs.getLong("cnt")),
                LocalDate.of(year, 1, 1).atStartOfDay(), LocalDate.of(year + 1, 1, 1).atStartOfDay());
        return new Statistics(year, usage, actions);
    }

    /** FUNC-11 처리 이력 */
    public List<HistoryView> history(long actorId, long requestId) {
        requireSelfOrAdmin(actor(actorId), owner(requestId).employeeId());
        return jdbc.query(Sql.HISTORY, (rs, i) -> new HistoryView(rs.getString("action"),
                rs.getObject("acted_at", LocalDateTime.class), rs.getString("note"), rs.getString("actor")),
                requestId);
    }

    /** FUNC-12 직원별 잔여 목록 */
    public List<EmployeeBalance> employees(long actorId, int year, Long departmentId) {
        requireAdmin(actorId);
        return jdbc.query(Sql.EMPLOYEES, (rs, i) -> new EmployeeBalance(rs.getLong("employee_id"),
                rs.getString("name"), rs.getObject("hire_date", LocalDate.class), rs.getString("department"),
                rs.getObject("granted", Integer.class), rs.getObject("carried", Integer.class),
                rs.getObject("remaining", Integer.class), rs.getObject("closed", Boolean.class)),
                year, departmentId, departmentId);
    }

    // ---------------------------------------------------------------- 잠금

    private void limitLockWait() {
        jdbc.execute(Sql.LOCK_TIMEOUT);
    }

    /** 부서 행을 잠근 뒤, 기다리는 동안 직원이 다른 부서로 옮겨지지 않았는지 확인한다. */
    private void lockDepartment(long employeeId, long departmentId) {
        jdbc.queryForObject(Sql.LOCK_DEPARTMENT, Long.class, departmentId);
        if (actor(employeeId).departmentId() != departmentId) {
            throw BizException.conflict("처리하는 동안 직원의 소속 부서가 바뀌었습니다. 다시 시도해 주세요.");
        }
    }

    private Balance lockBalance(long employeeId, int year) {
        return first(jdbc.query(Sql.LOCK_BALANCE, BALANCE, employeeId, year));
    }

    private Request lockRequest(long requestId) {
        return jdbc.queryForObject(Sql.LOCK_REQUEST, (rs, i) -> new Request(rs.getLong("request_id"),
                rs.getLong("employee_id"), rs.getInt("leave_year"), rs.getObject("leave_date", LocalDate.class),
                rs.getInt("start_hour"), rs.getInt("end_hour"), rs.getString("status")), requestId);
    }

    // ---------------------------------------------------------------- 검증

    private void checkHours(long typeId, int start, int end) {
        if (start < 9 || end > 17 || start >= end) {
            throw BizException.badRequest("휴가 시간은 09~17시 안에서 선택해 주세요.");
        }
        String type = first(jdbc.queryForList(Sql.TYPE_NAME, String.class, typeId));
        int hours = end - start;
        if (type == null) {
            throw BizException.badRequest("없는 휴가 유형입니다.");
        }
        switch (type) {
            case "연차" -> {
                if (hours != DAY_HOURS) {
                    throw BizException.badRequest("연차는 09~17시 하루 단위로 신청합니다.");
                }
            }
            case "반차" -> {
                if (hours != 4 || (start != 9 && start != 13)) {
                    throw BizException.badRequest("반차는 09~13시 또는 13~17시만 가능합니다.");
                }
            }
            default -> {
                if (hours > 7) {
                    throw BizException.badRequest("시간휴가는 1~7시간까지 신청할 수 있습니다.");
                }
            }
        }
    }

    private void checkHoliday(LocalDate date) {
        String holiday = first(jdbc.queryForList(Sql.HOLIDAY, String.class, date));
        if (holiday != null) {
            throw BizException.conflict("공휴일(" + holiday + ")에는 휴가를 사용할 수 없습니다.");
        }
    }

    private void checkOpen(Balance balance, int year) {
        if (balance == null) {
            throw BizException.conflict(year + "년 연차가 아직 부여되지 않았습니다.");
        }
        if (balance.closed()) {
            throw BizException.conflict(year + "년은 정산이 끝나 변경할 수 없습니다.");
        }
    }

    /** 신청 구간의 모든 시각에서 승인 후에도 ceil(N/3)명 이상 근무해야 한다. */
    private void checkHeadcount(long departmentId, Request r) {
        List<Headcount> hours = jdbc.query(Sql.HOURLY_HEADCOUNT,
                (rs, i) -> new Headcount(rs.getInt("h"), rs.getInt("absent"), rs.getInt("total")),
                departmentId, r.start(), r.end(), departmentId, r.date());
        for (Headcount h : hours) {
            int required = (h.total() + 2) / 3;
            int working = h.total() - (h.absent() + 1);
            if (working < required) {
                throw BizException.conflict("부서 최소 근무 인원(" + required + "명)이 부족해 승인할 수 없습니다. 승인하면 "
                        + h.hour() + "시 근무 인원이 " + working + "명입니다.");
            }
        }
    }

    private void checkYear(int year) {
        if (year < 2000 || year > 2099) {
            throw BizException.badRequest("연도를 확인해 주세요.");
        }
    }

    private void requirePending(Request request) {
        if (!"PENDING".equals(request.status())) {
            throw BizException.conflict("이미 " + label(request.status()) + "된 신청입니다.");
        }
    }

    // ---------------------------------------------------------------- 권한과 공통

    private Actor actor(long employeeId) {
        Actor actor = findActor(employeeId);
        if (actor == null) {
            throw BizException.unauthorized("다시 로그인해 주세요.");
        }
        return actor;
    }

    private Actor findActor(long employeeId) {
        return first(jdbc.query(Sql.ACTOR, (rs, i) -> new Actor(rs.getLong("employee_id"),
                rs.getString("role"), rs.getLong("department_id")), employeeId));
    }

    private Actor targetEmployee(long employeeId) {
        Actor target = findActor(employeeId);
        if (target == null || target.admin()) {
            throw BizException.notFound("일반 직원을 찾을 수 없습니다.");
        }
        return target;
    }

    private void requireAdmin(long actorId) {
        if (!actor(actorId).admin()) {
            throw BizException.forbidden("관리자만 사용할 수 있습니다.");
        }
    }

    private void requireSelfOrAdmin(Actor actor, long employeeId) {
        if (!actor.admin() && actor.id() != employeeId) {
            throw BizException.forbidden("본인의 정보만 조회할 수 있습니다.");
        }
    }

    private Owner owner(long requestId) {
        Owner owner = first(jdbc.query(Sql.REQUEST,
                (rs, i) -> new Owner(rs.getLong("employee_id"), rs.getLong("department_id")), requestId));
        if (owner == null) {
            throw BizException.notFound("신청을 찾을 수 없습니다.");
        }
        return owner;
    }

    private void changeStatus(Request request, String to, long actorId, String note) {
        if (jdbc.update(Sql.CHANGE_STATUS, to, request.id(), request.status()) != 1) {
            throw BizException.conflict("다른 요청이 먼저 처리했습니다. 새로고침해 주세요.");
        }
        jdbc.update(Sql.INSERT_HISTORY, request.id(), actorId, to, note);
    }

    private Settlement settlement(long employeeId, int year) {
        return first(jdbc.query(Sql.SETTLEMENT, SETTLEMENT, employeeId, year));
    }

    private boolean exists(String sql, Object... args) {
        return Boolean.TRUE.equals(jdbc.queryForObject(sql, Boolean.class, args));
    }

    private LocalDate today() {
        return LocalDate.now(clock);
    }

    private static RequestView requestView(ResultSet rs) throws SQLException {
        return new RequestView(rs.getLong("request_id"), rs.getLong("employee_id"), rs.getString("name"),
                rs.getString("department"), rs.getString("leave_type"), rs.getObject("leave_date", LocalDate.class),
                rs.getInt("start_hour"), rs.getInt("end_hour"), rs.getString("reason"), rs.getString("status"),
                rs.getObject("created_at", LocalDateTime.class));
    }

    private static String label(String status) {
        return switch (status) {
            case "APPROVED" -> "승인";
            case "REJECTED" -> "반려";
            case "CANCELLED" -> "취소";
            default -> "대기";
        };
    }

    private static <T> T first(List<T> list) {
        return list.isEmpty() ? null : list.get(0);
    }
}
