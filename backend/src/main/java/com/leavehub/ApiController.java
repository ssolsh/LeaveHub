package com.leavehub;

import com.leavehub.Views.BalanceView;
import com.leavehub.Views.DepartmentView;
import com.leavehub.Views.EmployeeBalance;
import com.leavehub.Views.HistoryView;
import com.leavehub.Views.LoginUser;
import com.leavehub.Views.Page;
import com.leavehub.Views.RequestView;
import com.leavehub.Views.SearchFilter;
import com.leavehub.Views.Settlement;
import com.leavehub.Views.Statistics;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.format.annotation.DateTimeFormat.ISO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.SessionAttribute;

/** HTTP 요청을 서비스로 연결한다. 로그인한 사번은 세션에서만 읽으므로 요청으로 바꿀 수 없다. */
@RestController
@RequestMapping("/api")
public class ApiController {

    private static final String ACTOR = "actorId";

    public record LoginBody(long employeeId, String password) {}

    public record ApplyBody(long typeId, LocalDate date, int start, int end, String reason) {}

    public record RejectBody(String note) {}

    public record GrantBody(int year, Integer hours) {}

    public record SettleBody(int year, int carryHours, BigDecimal hourlyRate) {}

    public record DepartmentBody(String name) {}

    public record EmployeeBody(String name, long departmentId, LocalDate hireDate, String password) {}

    public record MoveBody(long departmentId) {}

    private final AuthService auth;
    private final LeaveService leave;
    private final OrganizationService organization;
    private final FailurePoint failurePoint;

    public ApiController(AuthService auth, LeaveService leave, OrganizationService organization,
                         FailurePoint failurePoint) {
        this.auth = auth;
        this.leave = leave;
        this.organization = organization;
        this.failurePoint = failurePoint;
    }

    @Operation(tags = "1. 로그인", summary = "로그인 (FUNC-10)",
            description = "성공하면 세션 쿠키가 저장되어 이후 요청에 자동으로 쓰인다. 계정은 "
                    + "db/seed.sql 참고.")
    @PostMapping("/login")
    public LoginUser login(@RequestBody LoginBody body, HttpServletRequest request) {
        LoginUser user = auth.login(body.employeeId(), body.password());
        HttpSession session = request.getSession();
        request.changeSessionId();
        session.setAttribute(ACTOR, user.employeeId());
        return user;
    }

    @Operation(tags = "1. 로그인", summary = "로그아웃",
            description = "세션을 없앤다.")
    @PostMapping("/logout")
    public Map<String, Boolean> logout(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        if (session != null) {
            session.invalidate();
        }
        return Map.of("ok", true);
    }

    @Operation(tags = "1. 로그인", summary = "로그인한 사용자",
            description = "세션의 사용자 정보를 돌려준다.")
    @GetMapping("/me")
    public LoginUser me(@Parameter(hidden = true) @SessionAttribute(ACTOR) long actorId) {
        return auth.user(actorId);
    }

    @Operation(tags = "2. 휴가", summary = "연도별 잔여·정산 조회 (FUNC-01)",
            description = "직원은 본인만, 관리자는 모든 직원을 조회한다. 부여 전이면 granted, "
                    + "carried, remaining이 null이다.")
    @GetMapping("/balances/{employeeId}")
    public BalanceView balance(@Parameter(hidden = true) @SessionAttribute(ACTOR) long actorId, @PathVariable long employeeId,
                               @RequestParam int year) {
        return leave.balance(actorId, employeeId, year);
    }

    @Operation(tags = "2. 휴가", summary = "휴가 신청 (FUNC-02)",
            description = "직원만 사용한다. typeId는 1 연차(09~17), 2 반차(09~13 또는 "
                    + "13~17), 3 시간휴가(1~7시간)이다. 주말·공휴일·지난 날짜·시간 중복·잔여 "
                    + "부족은 거부한다.")
    @PostMapping("/requests")
    public Map<String, Long> apply(@Parameter(hidden = true) @SessionAttribute(ACTOR) long actorId, @RequestBody ApplyBody body) {
        if (body.date() == null) {
            throw BizException.badRequest("날짜를 선택해 주세요.");
        }
        long id = DbErrors.retryOnDeadlock(() -> leave.apply(actorId, body.typeId(), body.date(), body.start(),
                body.end(), body.reason()));
        return Map.of("requestId", id);
    }

    @Operation(tags = "2. 휴가", summary = "신청 검색 (FUNC-06)",
            description = "직원은 본인 신청만 나온다. status는 PENDING, APPROVED, "
                    + "REJECTED, CANCELLED이고 sort는 asc 또는 desc이다.")
    @GetMapping("/requests")
    public Page<RequestView> search(@Parameter(hidden = true) @SessionAttribute(ACTOR) long actorId,
                                    @RequestParam(required = false) Long employeeId,
                                    @RequestParam(required = false) Long departmentId,
                                    @RequestParam(required = false) Long typeId,
                                    @RequestParam(required = false) String status,
                                    @RequestParam @DateTimeFormat(iso = ISO.DATE) LocalDate from,
                                    @RequestParam @DateTimeFormat(iso = ISO.DATE) LocalDate to,
                                    @RequestParam(defaultValue = "desc") String sort,
                                    @RequestParam(defaultValue = "0") int page,
                                    @RequestParam(defaultValue = "10") int size) {
        return leave.search(actorId,
                new SearchFilter(employeeId, departmentId, typeId, status, from, to, sort, page, size));
    }

    @Operation(tags = "3. 관리자", summary = "휴가 승인 (FUNC-03)",
            description = "부서 → 신청 → 잔여 순으로 잠그고 잔여, 시간 중복, 최소 근무 인원 1/3을 다시 "
                    + "검증한다. X-Demo-Fail은 시연 모드에서 롤백을 확인할 때만 true로 보낸다.")
    @PostMapping("/requests/{id}/approve")
    public Map<String, Boolean> approve(@Parameter(hidden = true) @SessionAttribute(ACTOR) long actorId, @PathVariable long id,
                                        @RequestHeader(value = "X-Demo-Fail", defaultValue = "false") boolean fail) {
        failurePoint.arm(fail);
        try {
            DbErrors.retryOnDeadlock(() -> leave.approve(actorId, id));
        } finally {
            failurePoint.clear();
        }
        return Map.of("ok", true);
    }

    @Operation(tags = "3. 관리자", summary = "휴가 반려 (FUNC-04)",
            description = "대기 신청을 사유와 함께 반려한다.")
    @PostMapping("/requests/{id}/reject")
    public Map<String, Boolean> reject(@Parameter(hidden = true) @SessionAttribute(ACTOR) long actorId, @PathVariable long id,
                                       @RequestBody RejectBody body) {
        DbErrors.retryOnDeadlock(() -> leave.reject(actorId, id, body.note()));
        return Map.of("ok", true);
    }

    @Operation(tags = "2. 휴가", summary = "휴가 취소 (FUNC-05)",
            description = "대기 건은 본인, 승인 건은 휴가일 전까지 관리자가 취소한다. 승인 건은 잔여를 "
                    + "복구한다.")
    @PostMapping("/requests/{id}/cancel")
    public Map<String, Boolean> cancel(@Parameter(hidden = true) @SessionAttribute(ACTOR) long actorId, @PathVariable long id) {
        DbErrors.retryOnDeadlock(() -> leave.cancel(actorId, id));
        return Map.of("ok", true);
    }

    @Operation(tags = "2. 휴가", summary = "처리 이력 (FUNC-11)",
            description = "신청한 본인 또는 관리자가 조회한다.")
    @GetMapping("/requests/{id}/history")
    public List<HistoryView> history(@Parameter(hidden = true) @SessionAttribute(ACTOR) long actorId, @PathVariable long id) {
        return leave.history(actorId, id);
    }

    @Operation(tags = "3. 관리자", summary = "직원별 잔여 목록 (FUNC-12)",
            description = "departmentId를 비우면 전체 부서를 조회한다.")
    @GetMapping("/employees")
    public List<EmployeeBalance> employees(@Parameter(hidden = true) @SessionAttribute(ACTOR) long actorId, @RequestParam int year,
                                           @RequestParam(required = false) Long departmentId) {
        return leave.employees(actorId, year, departmentId);
    }

    @Operation(tags = "3. 관리자", summary = "연차 부여 (FUNC-08)",
            description = "근속 1년 이상은 자동 계산하므로 hours를 무시한다. 1년 미만은 hours에 "
                    + "1~88을 입력한다.")
    @PostMapping("/employees/{id}/grant")
    public Map<String, Integer> grant(@Parameter(hidden = true) @SessionAttribute(ACTOR) long actorId, @PathVariable long id,
                                      @RequestBody GrantBody body) {
        int granted = DbErrors.retryOnDeadlock(() -> leave.grant(actorId, id, body.year(), body.hours()));
        return Map.of("grantedHours", granted);
    }

    @Operation(tags = "3. 관리자", summary = "연말 정산 (FUNC-09)",
            description = "끝난 연도만 정산한다. carryHours만 이월하고 나머지 잔여는 "
                    + "hourlyRate를 곱해 수당으로 정산한다.")
    @PostMapping("/employees/{id}/settle")
    public Settlement settle(@Parameter(hidden = true) @SessionAttribute(ACTOR) long actorId, @PathVariable long id,
                             @RequestBody SettleBody body) {
        return DbErrors.retryOnDeadlock(
                () -> leave.settle(actorId, id, body.year(), body.carryHours(), body.hourlyRate()));
    }

    @Operation(tags = "3. 관리자", summary = "월별·부서별 통계 (FUNC-07)",
            description = "휴가 사용 시간과 처리 건수를 집계한다.")
    @GetMapping("/statistics")
    public Statistics statistics(@Parameter(hidden = true) @SessionAttribute(ACTOR) long actorId, @RequestParam int year) {
        return leave.statistics(actorId, year);
    }

    @Operation(tags = "4. 조직", summary = "부서 목록 (FUNC-13)", description = "부서별 일반 직원 수를 함께 돌려준다.")
    @GetMapping("/departments")
    public List<DepartmentView> departments(@Parameter(hidden = true) @SessionAttribute(ACTOR) long actorId) {
        return organization.departments(actorId);
    }

    @Operation(tags = "4. 조직", summary = "부서 등록 (FUNC-14)", description = "같은 이름은 등록할 수 없다.")
    @PostMapping("/departments")
    public Map<String, Long> addDepartment(@Parameter(hidden = true) @SessionAttribute(ACTOR) long actorId,
                                           @RequestBody DepartmentBody body) {
        return Map.of("departmentId", organization.addDepartment(actorId, body.name()));
    }

    @Operation(tags = "4. 조직", summary = "직원 등록 (FUNC-15)",
            description = "일반 직원을 등록하고 발급한 사번을 돌려준다. 비밀번호는 8자 이상이며 해시로 저장한다.")
    @PostMapping("/employees")
    public Map<String, Long> addEmployee(@Parameter(hidden = true) @SessionAttribute(ACTOR) long actorId,
                                         @RequestBody EmployeeBody body) {
        return Map.of("employeeId", organization.addEmployee(actorId, body.name(), body.departmentId(),
                body.hireDate(), body.password()));
    }

    @Operation(tags = "4. 조직", summary = "부서 이동 (FUNC-16)",
            description = "예정된 휴가가 있거나 기존 부서의 최소 근무 인원이 깨지면 거부한다. 과거 통계는 바뀌지 않는다.")
    @PostMapping("/employees/{id}/move")
    public Map<String, Boolean> move(@Parameter(hidden = true) @SessionAttribute(ACTOR) long actorId, @PathVariable long id,
                                     @RequestBody MoveBody body) {
        DbErrors.retryOnDeadlock(() -> organization.moveEmployee(actorId, id, body.departmentId()));
        return Map.of("ok", true);
    }
}
