package com.leavehub;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.leavehub.Views.SearchFilter;
import com.leavehub.Views.Settlement;
import com.leavehub.Views.Usage;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.annotation.EnableTransactionManagement;

/**
 * 명세서 Test 시트의 테스트를 실제 PostgreSQL에서 실행한다.
 *
 * <p>테스트마다 schema.sql과 seed.sql로 DB를 초기화하므로 이름이 _test로 끝나는 DB에서만 실행된다.
 * 오늘 날짜는 2026-12-16으로 고정한다.
 */
class LeaveHubTest {

    private static final String URL =
            System.getenv().getOrDefault("TEST_DB_URL", "jdbc:postgresql://localhost:5432/leavehub_test");
    private static final long ADMIN_A = 9001;
    private static final long ADMIN_B = 9002;
    private static final BigDecimal RATE = new BigDecimal("10000");

    @Configuration
    @EnableTransactionManagement(proxyTargetClass = true)
    static class TestConfig {
        @Bean
        DataSource dataSource() {
            return new DriverManagerDataSource(URL,
                    System.getenv().getOrDefault("DB_USER", System.getProperty("user.name")),
                    System.getenv().getOrDefault("DB_PASSWORD", ""));
        }

        @Bean
        JdbcTemplate jdbcTemplate(DataSource dataSource) {
            return new JdbcTemplate(dataSource);
        }

        @Bean
        DataSourceTransactionManager transactionManager(DataSource dataSource) {
            return new DataSourceTransactionManager(dataSource);
        }

        @Bean
        Clock clock() {
            ZoneId seoul = ZoneId.of("Asia/Seoul");
            return Clock.fixed(ZonedDateTime.of(2026, 12, 16, 10, 0, 0, 0, seoul).toInstant(), seoul);
        }

        @Bean
        FailurePoint failurePoint() {
            return new FailurePoint(true);
        }

        @Bean
        LeaveService leaveService(JdbcTemplate jdbc, Clock clock, FailurePoint failurePoint) {
            return new LeaveService(jdbc, clock, failurePoint);
        }

        @Bean
        OrganizationService organizationService(JdbcTemplate jdbc, Clock clock) {
            return new OrganizationService(jdbc, clock);
        }

        @Bean
        AuthService authService(JdbcTemplate jdbc, FailurePoint failurePoint) {
            return new AuthService(jdbc, failurePoint);
        }
    }

    private static AnnotationConfigApplicationContext context;
    private static LeaveService leave;
    private static OrganizationService organization;
    private static AuthService auth;
    private static FailurePoint failurePoint;
    private static JdbcTemplate jdbc;
    private static DataSource dataSource;

    @BeforeAll
    static void start() {
        assertTrue(URL.split("\\?")[0].endsWith("_test"), "이름이 _test로 끝나는 DB에서만 실행합니다: " + URL);
        context = new AnnotationConfigApplicationContext(TestConfig.class);
        leave = context.getBean(LeaveService.class);
        organization = context.getBean(OrganizationService.class);
        auth = context.getBean(AuthService.class);
        failurePoint = context.getBean(FailurePoint.class);
        jdbc = context.getBean(JdbcTemplate.class);
        dataSource = context.getBean(DataSource.class);
    }

    @AfterAll
    static void stop() {
        if (context != null) {
            context.close();
        }
    }

    @BeforeEach
    void resetDatabase() throws Exception {
        for (String file : List.of("schema.sql", "seed.sql")) {
            try (Connection c = dataSource.getConnection(); Statement s = c.createStatement()) {
                s.execute(Files.readString(Path.of("..", "db", file)));
            }
        }
    }

    /** 모든 테스트가 끝날 때마다 check.sql의 일관성 규칙을 확인한다. */
    @AfterEach
    void dataStaysConsistent() throws Exception {
        jdbc.query(Files.readString(Path.of("..", "db", "check.sql")),
                rs -> {
                    assertEquals(0, rs.getInt("violations"), rs.getString("rule"));
                });
    }

    // ------------------------------------------------------------ 도우미

    private static LocalDate day(int month, int day) {
        return LocalDate.of(2026, month, day);
    }

    private static int remaining(long employeeId, int year) {
        return jdbc.queryForObject("SELECT remaining FROM leave_balance WHERE employee_id=? AND leave_year=?",
                Integer.class, employeeId, year);
    }

    private static long requestId(String reason) {
        return jdbc.queryForObject("SELECT request_id FROM leave_request WHERE reason=?", Long.class, reason);
    }

    private static String status(long requestId) {
        return jdbc.queryForObject("SELECT status FROM leave_request WHERE request_id=?", String.class, requestId);
    }

    private static int count(String table) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class);
    }

    private static int historyCount(long requestId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM leave_history WHERE request_id=?", Integer.class, requestId);
    }

    private static void rejected(int status, String messagePart, Runnable action) {
        BizException e = assertThrows(BizException.class, action::run);
        assertTrue(e.getMessage().contains(messagePart), e.getMessage());
        assertEquals(status, e.status());
    }

    /** 두 작업을 동시에 시작하고 실패한 예외 목록을 돌려준다. */
    private static List<Exception> together(Runnable a, Runnable b) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch startLine = new CountDownLatch(1);
        List<Future<?>> futures = new ArrayList<>();
        for (Runnable r : List.of(a, b)) {
            futures.add(pool.submit(() -> {
                startLine.await();
                r.run();
                return null;
            }));
        }
        startLine.countDown();
        List<Exception> failures = new ArrayList<>();
        for (Future<?> f : futures) {
            try {
                f.get(20, TimeUnit.SECONDS);
            } catch (java.util.concurrent.ExecutionException e) {
                failures.add((Exception) e.getCause());
            }
        }
        pool.shutdown();
        return failures;
    }

    // ------------------------------------------------------------ 명세서 테스트

    @Test
    @DisplayName("TEST-01 반차 신청·승인")
    void test01() {
        long id = leave.apply(1001, 2, day(12, 28), 9, 13, "병원");
        assertEquals("PENDING", status(id));
        assertEquals(16, remaining(1001, 2026));
        leave.approve(ADMIN_A, id);
        assertEquals("APPROVED", status(id));
        assertEquals(12, remaining(1001, 2026));
        assertEquals(1, historyCount(id));
    }

    @Test
    @DisplayName("TEST-02 동시 승인에서 부서 최소 근무 인원 1/3 유지")
    void test02() throws Exception {
        long a = requestId("SC-02 동시 승인 A");
        long b = requestId("SC-02 동시 승인 B");
        List<Exception> failures = together(() -> leave.approve(ADMIN_A, a), () -> leave.approve(ADMIN_B, b));
        assertEquals(1, failures.size());
        assertTrue(failures.get(0).getMessage().contains("최소 근무 인원(3명)"), failures.get(0).getMessage());
        assertEquals(List.of("APPROVED", "PENDING"), List.of(status(a), status(b)).stream().sorted().toList());
        assertEquals(1, historyCount(a) + historyCount(b));
    }

    @Test
    @DisplayName("TEST-03 동시 승인에서 잔여 초과 차감 방지")
    void test03() throws Exception {
        long a = requestId("SC-05 동시 승인 A");
        long b = requestId("SC-05 동시 승인 B");
        List<Exception> failures = together(() -> leave.approve(ADMIN_A, a), () -> leave.approve(ADMIN_B, b));
        assertEquals(1, failures.size());
        assertTrue(failures.get(0).getMessage().contains("잔여 휴가가 부족"), failures.get(0).getMessage());
        assertEquals(0, remaining(1006, 2026));
    }

    @Test
    @DisplayName("TEST-04 시간 중복 신청 거부")
    void test04() throws Exception {
        leave.approve(ADMIN_A, leave.apply(1001, 2, day(12, 28), 9, 13, "병원"));
        int before = count("leave_request");
        rejected(409, "이미 대기 중이거나 승인된", () -> leave.apply(1001, 3, day(12, 28), 12, 14, "중복"));
        assertEquals(before, count("leave_request"));
        // 신청 버튼을 두 번 눌러 같은 신청이 동시에 들어와도 한 건만 저장된다.
        Runnable twice = () -> leave.apply(2003, 3, day(12, 24), 9, 10, "이중 제출");
        assertEquals(1, together(twice, twice).size());
        assertEquals(before + 1, count("leave_request"));
    }

    @Test
    @DisplayName("TEST-05 차감 후 오류가 나면 전체 롤백")
    void test05() {
        long id = requestId("SC-06 롤백 대상");
        failurePoint.arm(true);
        try {
            assertThrows(IllegalStateException.class, () -> leave.approve(ADMIN_A, id));
        } finally {
            failurePoint.clear();
        }
        assertEquals(76, remaining(1009, 2026));
        assertEquals("PENDING", status(id));
        assertEquals(0, historyCount(id));
        leave.approve(ADMIN_A, id);
        assertEquals(72, remaining(1009, 2026));
    }

    @Test
    @DisplayName("TEST-06 승인 취소는 한 번만 복구")
    void test06() {
        long id = requestId("SC-03 취소 대상");
        assertEquals(12, remaining(2001, 2026));
        leave.cancel(ADMIN_A, id);
        assertEquals(16, remaining(2001, 2026));
        rejected(409, "이미 취소된", () -> leave.cancel(ADMIN_A, id));
        assertEquals(16, remaining(2001, 2026));
    }

    @Test
    @DisplayName("TEST-07 권한 위반")
    void test07() {
        long others = requestId("SC-03 취소 대상");
        long pending = requestId("SC-06 롤백 대상");
        rejected(403, "본인의 정보만", () -> leave.balance(1001, 1002, 2026));
        rejected(403, "본인의 정보만", () -> leave.history(1001, others));
        rejected(403, "본인의 신청만", () -> leave.cancel(1001, pending));
        rejected(403, "관리자만", () -> leave.approve(1001, pending));
        rejected(403, "관리자만", () -> leave.reject(1001, pending, "x"));
        rejected(403, "관리자만", () -> leave.grant(1001, 1001, 2027, null));
        rejected(403, "관리자만", () -> leave.settle(1001, 1007, 2025, 0, RATE));
        rejected(403, "관리자만", () -> leave.employees(1001, 2026, null));
        rejected(403, "관리자만", () -> leave.statistics(1001, 2026));
        // 다른 사번을 넣어 검색해도 본인 신청만 나온다.
        var page = leave.search(1001,
                new SearchFilter(1002L, null, null, null, day(1, 1), day(12, 31), "asc", 0, 100));
        assertTrue(page.total() > 0);
        assertTrue(page.items().stream().allMatch(r -> r.employeeId() == 1001));
        assertEquals("PENDING", status(pending));
    }

    @Test
    @DisplayName("TEST-08 반려")
    void test08() {
        long id = requestId("SC-03 반려 대상");
        int before = remaining(2002, 2026);
        rejected(400, "반려 사유", () -> leave.reject(ADMIN_A, id, " "));
        leave.reject(ADMIN_A, id, "업무 일정");
        assertEquals("REJECTED", status(id));
        assertEquals(before, remaining(2002, 2026));
        var history = leave.history(2002, id);
        assertEquals(1, history.size());
        assertEquals("업무 일정", history.get(0).note());
    }

    @Test
    @DisplayName("TEST-09 중복 부여 거부")
    void test09() {
        leave.settle(ADMIN_A, 1007, 2025, 24, RATE);
        assertEquals(120, leave.grant(ADMIN_A, 1007, 2026, null));
        rejected(409, "이미 부여", () -> leave.grant(ADMIN_A, 1007, 2026, null));
        assertEquals(144, remaining(1007, 2026));
    }

    @Test
    @DisplayName("TEST-10 연말 정산")
    void test10() {
        Settlement s = leave.settle(ADMIN_A, 1007, 2025, 24, RATE);
        assertEquals(24, s.carryHours());
        assertEquals(16, s.paidHours());
        assertEquals(0, new BigDecimal("160000").compareTo(s.amount()));
        var last = leave.balance(1007, 1007, 2025);
        assertEquals(0, last.remaining());
        assertTrue(last.closed());
        assertEquals(24, leave.balance(1007, 1007, 2026).carried());
    }

    @Test
    @DisplayName("TEST-11 중복 정산 거부")
    void test11() throws Exception {
        Runnable settle = () -> leave.settle(ADMIN_A, 1007, 2025, 24, RATE);
        List<Exception> failures = together(settle, settle);
        assertEquals(1, failures.size());
        assertTrue(failures.get(0).getMessage().contains("이미 정산"), failures.get(0).getMessage());
        assertEquals(24, remaining(1007, 2026));
    }

    @Test
    @DisplayName("TEST-12 잘못된 시간 거부")
    void test12() {
        int before = count("leave_request");
        rejected(400, "09~17시", () -> leave.apply(1001, 3, day(12, 28), 17, 18, "x"));
        rejected(400, "반차는", () -> leave.apply(1001, 2, day(12, 28), 10, 14, "x"));
        rejected(400, "연차는", () -> leave.apply(1001, 1, day(12, 28), 9, 13, "x"));
        rejected(400, "시간휴가는", () -> leave.apply(1001, 3, day(12, 28), 9, 17, "x"));
        rejected(400, "없는 휴가 유형", () -> leave.apply(1001, 99, day(12, 28), 9, 13, "x"));
        rejected(400, "사유", () -> leave.apply(1001, 2, day(12, 28), 9, 13, " "));
        assertEquals(before, count("leave_request"));
    }

    @Test
    @DisplayName("TEST-13 잔여·정산 조회")
    void test13() {
        leave.settle(ADMIN_A, 1007, 2025, 24, RATE);
        leave.grant(ADMIN_A, 1007, 2026, null);
        var last = leave.balance(1007, 1007, 2025);
        assertEquals(0, new BigDecimal("160000").compareTo(last.settlement().amount()));
        var now = leave.balance(1007, 1007, 2026);
        assertEquals(remaining(1007, 2026), now.remaining());
        assertNull(now.settlement());
        assertNull(leave.balance(1007, 1007, 2030).granted());
        assertEquals(30, leave.employees(ADMIN_A, 2026, null).size());
        assertEquals(9, leave.employees(ADMIN_A, 2026, 1L).size());
    }

    @Test
    @DisplayName("TEST-14 통계와 원본 합계 일치")
    void test14() {
        var stats = leave.statistics(ADMIN_A, 2026);
        long expected = jdbc.queryForObject("SELECT SUM(end_hour-start_hour) FROM leave_request "
                + "WHERE leave_year=2026 AND status='APPROVED'", Long.class);
        assertEquals(expected, stats.usage().stream().mapToLong(Usage::usedHours).sum());
        long actions = jdbc.queryForObject("SELECT COUNT(*) FROM leave_history "
                + "WHERE acted_at >= '2026-01-01' AND acted_at < '2027-01-01'", Long.class);
        assertEquals(actions, stats.actions().stream().mapToLong(Views.ActionCount::count).sum());
    }

    @Test
    @DisplayName("TEST-15 로그인 실패는 같은 문구")
    void test15() {
        String seedPassword = "leave1234";
        assertEquals("EMPLOYEE", auth.login(1001, seedPassword).role());
        assertEquals("ADMIN", auth.login(9001, seedPassword).role());
        String wrong = assertThrows(BizException.class, () -> auth.login(1001, "wrong")).getMessage();
        String missing = assertThrows(BizException.class, () -> auth.login(123456, seedPassword)).getMessage();
        assertEquals(wrong, missing);
    }

    @Test
    @DisplayName("TEST-16 DB 제약조건 위반 거부")
    void test16() {
        for (String sql : List.of(
                "INSERT INTO department(name) VALUES ('개발팀')",
                "INSERT INTO employee(department_id,name,role,password_hash,hire_date) "
                        + "VALUES (999,'x','EMPLOYEE','x','2020-01-01')",
                "UPDATE leave_request SET end_hour=18 WHERE request_id=1",
                "UPDATE leave_balance SET remaining=-1 WHERE employee_id=1001 AND leave_year=2026")) {
            assertThrows(DataIntegrityViolationException.class, () -> jdbc.update(sql), sql);
        }
    }

    // TEST-17(인덱스 전후 비교)은 db/perf.sql로 실행한다.

    @Test
    @DisplayName("TEST-18 근무 인원은 시간대별로 판정")
    void test18() {
        leave.approve(ADMIN_A, requestId("SC-02 동시 승인 A"));
        rejected(409, "최소 근무 인원", () -> leave.approve(ADMIN_A, requestId("SC-02 동시 승인 B")));
        long afternoon = leave.apply(1003, 2, day(12, 29), 13, 17, "오후도 휴가");
        leave.approve(ADMIN_A, afternoon);
        assertEquals("APPROVED", status(afternoon));
    }

    @Test
    @DisplayName("TEST-19 같은 신청을 동시에 승인")
    void test19() throws Exception {
        long id = requestId("SC-06 롤백 대상");
        List<Exception> failures = together(() -> leave.approve(ADMIN_A, id), () -> leave.approve(ADMIN_B, id));
        assertEquals(1, failures.size());
        assertTrue(failures.get(0).getMessage().contains("이미 승인된"), failures.get(0).getMessage());
        assertEquals(72, remaining(1009, 2026));
        assertEquals(1, historyCount(id));
    }

    @Test
    @DisplayName("TEST-20 정산 조건 위반")
    void test20() {
        rejected(409, "이월 시간은 0~40", () -> leave.settle(ADMIN_A, 1007, 2025, 41, RATE));
        rejected(409, "대기 중인 신청", () -> leave.settle(ADMIN_A, 1008, 2025, 10, RATE));
        rejected(409, "끝난 뒤", () -> leave.settle(ADMIN_A, 1001, 2026, 0, RATE));
        rejected(400, "시간당 수당", () -> leave.settle(ADMIN_A, 1007, 2025, 24, new BigDecimal("-1")));
        assertEquals(40, remaining(1007, 2025));
        assertEquals(56, remaining(1008, 2025));
    }

    @Test
    @DisplayName("TEST-21 주말·공휴일·지난 날짜 거부")
    void test21() {
        int before = count("leave_request");
        rejected(400, "주말", () -> leave.apply(1001, 3, day(12, 19), 9, 10, "x"));
        rejected(409, "성탄절", () -> leave.apply(1001, 3, day(12, 25), 9, 10, "x"));
        rejected(409, "신정", () -> leave.apply(1001, 3, LocalDate.of(2027, 1, 1), 9, 10, "x"));
        rejected(400, "지난 날짜", () -> leave.apply(1001, 3, day(12, 15), 9, 10, "x"));
        assertEquals(before, count("leave_request"));
    }

    @Test
    @DisplayName("TEST-22 휴가일이 지난 건은 취소·승인 거부")
    void test22() {
        long used = jdbc.queryForObject("SELECT MAX(request_id) FROM leave_request WHERE employee_id=1001 "
                + "AND status='APPROVED' AND leave_date < '2026-12-01' AND leave_year=2026", Long.class);
        rejected(409, "지난 휴가", () -> leave.cancel(ADMIN_A, used));
        assertEquals(16, remaining(1001, 2026));
        // 처리하지 않은 채 날짜가 지난 신청은 승인할 수 없고 반려만 할 수 있다.
        long late = requestId("SC-08 미결 신청");
        rejected(409, "휴가일이 지난 신청", () -> leave.approve(ADMIN_A, late));
        assertEquals("PENDING", status(late));
        assertEquals(56, remaining(1008, 2025));
        leave.reject(ADMIN_A, late, "휴가일이 지남");
        assertEquals("REJECTED", status(late));
    }

    @Test
    @DisplayName("TEST-23 잠금 대기 5초 초과 시 롤백")
    void test23() throws Exception {
        long id = requestId("SC-06 롤백 대상");
        try (Connection other = dataSource.getConnection(); Statement s = other.createStatement()) {
            other.setAutoCommit(false);
            s.execute("SELECT 1 FROM department WHERE department_id=1 FOR UPDATE");
            long started = System.nanoTime();
            RuntimeException e = assertThrows(RuntimeException.class, () -> leave.approve(ADMIN_A, id));
            assertEquals(DbErrors.LOCK_TIMEOUT, DbErrors.sqlState(e));
            assertTrue(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started) >= 4900);
            other.rollback();
        }
        assertEquals("PENDING", status(id));
        assertEquals(76, remaining(1009, 2026));
        leave.approve(ADMIN_A, id);
        assertEquals("APPROVED", status(id));
    }

    @Test
    @DisplayName("TEST-24 근속연수별 자동 계산")
    void test24() {
        assertEquals(152, leave.grant(ADMIN_A, 4002, 2027, null));
        assertEquals(200, leave.grant(ADMIN_A, 4001, 2027, null));
        // 1년 이상이면 입력한 시간은 무시하고 자동 계산값을 쓴다.
        assertEquals(128, leave.grant(ADMIN_A, 1001, 2027, 999));
    }

    @Test
    @DisplayName("TEST-25 근속 1년 미만 부여")
    void test25() {
        rejected(400, "1년 미만", () -> leave.grant(ADMIN_A, 3006, 2026, null));
        rejected(400, "1년 미만", () -> leave.grant(ADMIN_A, 3006, 2026, 89));
        rejected(409, "입사 전", () -> leave.grant(ADMIN_A, 3006, 2025, 8));
        assertEquals(72, leave.grant(ADMIN_A, 3006, 2026, 72));
        assertEquals(72, remaining(3006, 2026));
    }

    @Test
    @DisplayName("TEST-26 신청 후 공휴일로 지정되면 승인 거부")
    void test26() {
        long id = requestId("SC-06 롤백 대상");
        jdbc.update("INSERT INTO holiday VALUES ('2026-12-28','임시공휴일')");
        // 이미 승인된 SC-03 건은 일관성 점검에 걸리지 않도록 먼저 취소한다.
        leave.cancel(ADMIN_A, requestId("SC-03 취소 대상"));
        rejected(409, "임시공휴일", () -> leave.approve(ADMIN_A, id));
        assertEquals("PENDING", status(id));
        assertEquals(76, remaining(1009, 2026));
    }

    @Test
    @DisplayName("TEST-27 실제 교착 상태에서 자동 재시도로 승인")
    void test27() throws Exception {
        long id = requestId("SC-06 롤백 대상");
        int[] attempts = {0};
        List<String> states = new ArrayList<>();
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try (Connection other = dataSource.getConnection(); Statement s = other.createStatement()) {
            other.setAutoCommit(false);
            // 반대 순서: 신청 행을 먼저 잠근다.
            s.execute("SELECT 1 FROM leave_request WHERE request_id=" + id + " FOR UPDATE");
            Future<?> approval = pool.submit(() -> DbErrors.retryOnDeadlock(() -> {
                attempts[0]++;
                try {
                    leave.approve(ADMIN_A, id);
                } catch (RuntimeException e) {
                    states.add(DbErrors.sqlState(e));
                    throw e;
                }
            }));
            // 승인이 부서 행을 잠그고 신청 행을 기다릴 때까지 확인한 뒤, 그 부서 행을 요청해 서로 기다리게 만든다.
            while (jdbc.queryForObject("SELECT COUNT(*) FROM pg_stat_activity WHERE datname=current_database() "
                    + "AND wait_event_type='Lock'", Integer.class) == 0) {
                Thread.sleep(20);
            }
            s.execute("SELECT 1 FROM department WHERE department_id=1 FOR UPDATE");
            other.rollback();
            approval.get(20, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }
        assertEquals(List.of(DbErrors.DEADLOCK), states);
        assertEquals(2, attempts[0]);
        assertEquals("APPROVED", status(id));
        assertEquals(72, remaining(1009, 2026));
        assertEquals(1, historyCount(id));
    }

    @Test
    @DisplayName("TEST-28 SQL을 직접 실행해도 DB가 규칙 위반을 거부")
    void test28() throws Exception {
        String insert = "INSERT INTO leave_request(employee_id,department_id,type_id,leave_year,leave_date,start_hour,"
                + "end_hour,reason,status) VALUES (1001,1,3,2026,'2026-12-29',12,14,'직접 입력','APPROVED')";
        RuntimeException overlap = assertThrows(RuntimeException.class, () -> jdbc.update(insert));
        assertEquals("23P01", DbErrors.sqlState(overlap));

        // 트랜잭션 2개가 잔여·이력 처리 없이 상태만 동시에 바꾸려 한다. 성공한 쪽도 확인 후 되돌린다.
        String update = "UPDATE leave_request SET status='APPROVED' WHERE request_id=";
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try (Connection first = dataSource.getConnection(); Statement s = first.createStatement()) {
            first.setAutoCommit(false);
            assertEquals(1, s.executeUpdate(update + requestId("SC-02 동시 승인 A")));
            long b = requestId("SC-02 동시 승인 B");
            Future<?> second = pool.submit(() -> jdbc.update(update + b));
            Thread.sleep(300);
            assertTrue(!second.isDone(), "두 번째 승인은 부서 행 잠금을 기다려야 한다");
            first.commit();
            Exception e = assertThrows(java.util.concurrent.ExecutionException.class,
                    () -> second.get(20, TimeUnit.SECONDS));
            assertEquals("23514", DbErrors.sqlState(e));
        } finally {
            pool.shutdownNow();
        }
        assertEquals("PENDING", status(requestId("SC-02 동시 승인 B")));
        jdbc.update("UPDATE leave_request SET status='PENDING' WHERE reason='SC-02 동시 승인 A'");
    }

    @Test
    @DisplayName("TEST-29 부서와 직원 등록")
    void test29() {
        String password = "first-day-2026";
        long department = organization.addDepartment(ADMIN_A, "기획팀");
        long id = organization.addEmployee(ADMIN_A, "새 직원", department, day(12, 1), password);
        assertEquals(department, auth.login(id, password).departmentId());
        assertEquals(1, organization.departments(ADMIN_A).stream()
                .filter(d -> d.departmentId() == department).findFirst().orElseThrow().employees());
        assertEquals(40, leave.grant(ADMIN_A, id, 2026, 40));
        rejected(409, "이미 있습니다", () -> organization.addDepartment(ADMIN_A, "기획팀"));
        rejected(400, "부서 이름", () -> organization.addDepartment(ADMIN_A, " "));
        rejected(400, "비밀번호", () -> organization.addEmployee(ADMIN_A, "x", department, day(12, 1), "short"));
        rejected(404, "부서", () -> organization.addEmployee(ADMIN_A, "x", 999, day(12, 1), password));
        rejected(403, "관리자만", () -> organization.addDepartment(1001, "x"));
        rejected(403, "관리자만", () -> organization.addEmployee(1001, "x", department, day(12, 1), password));
        rejected(403, "관리자만", () -> organization.moveEmployee(1001, 4002, 2));
        rejected(403, "관리자만", () -> organization.departments(1001));
    }

    @Test
    @DisplayName("TEST-30 부서를 옮겨도 과거 통계 유지")
    void test30() throws Exception {
        var before2025 = leave.statistics(ADMIN_A, 2025);
        var before2026 = leave.statistics(ADMIN_A, 2026);
        organization.moveEmployee(ADMIN_A, 4002, 2);
        assertEquals(2, auth.user(4002).departmentId());
        assertEquals(before2025, leave.statistics(ADMIN_A, 2025));
        assertEquals(before2026, leave.statistics(ADMIN_A, 2026));
        // 옮긴 뒤의 새 신청은 새 부서로 기록된다.
        long id = leave.apply(4002, 3, day(12, 28), 9, 10, "이동 후 신청");
        assertEquals(2, jdbc.queryForObject("SELECT department_id FROM leave_request WHERE request_id=?",
                Integer.class, id));
        // 반대 방향으로 동시에 옮겨도 교착 없이 모두 처리된다.
        assertEquals(0, together(() -> organization.moveEmployee(ADMIN_A, 3001, 4),
                () -> organization.moveEmployee(ADMIN_B, 4003, 3)).size());
    }

    @Test
    @DisplayName("TEST-31 옮길 수 없는 경우 거부")
    void test31() {
        rejected(409, "휴가가 있습니다", () -> organization.moveEmployee(ADMIN_A, 1001, 2));
        leave.approve(ADMIN_A, requestId("SC-02 동시 승인 A"));
        rejected(409, "최소 근무 인원(3명)", () -> organization.moveEmployee(ADMIN_A, 1007, 2));
        rejected(400, "이미 그 부서", () -> organization.moveEmployee(ADMIN_A, 1007, 1));
        rejected(404, "부서를", () -> organization.moveEmployee(ADMIN_A, 1007, 999));
        assertEquals(1, auth.user(1001).departmentId());
        assertEquals(1, auth.user(1007).departmentId());
    }

    @Test
    @DisplayName("교착 상태는 최대 3회 재시도")
    void retriesDeadlock() {
        int[] calls = {0};
        Runnable deadlocked = () -> {
            calls[0]++;
            throw new RuntimeException(new java.sql.SQLException("deadlock", DbErrors.DEADLOCK));
        };
        assertThrows(RuntimeException.class, () -> DbErrors.retryOnDeadlock(deadlocked));
        assertEquals(4, calls[0]);
    }
}
