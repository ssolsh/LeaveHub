package com.leavehub;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/** 화면과 주고받는 값 */
public final class Views {
    private Views() {}

    public record LoginUser(long employeeId, String name, String role, long departmentId, boolean demo) {}

    /** 아직 부여·이월되지 않은 연도면 granted, carried, remaining이 null이다. */
    public record BalanceView(long employeeId, int year, Integer granted, Integer carried, Integer remaining,
                              boolean closed, Settlement settlement) {}

    public record Settlement(int carryHours, int paidHours, BigDecimal hourlyRate, BigDecimal amount,
                             LocalDateTime settledAt) {}

    public record RequestView(long requestId, long employeeId, String employeeName, String department,
                              String leaveType, LocalDate leaveDate, int startHour, int endHour, String reason,
                              String status, LocalDateTime createdAt) {}

    public record Page<T>(List<T> items, long total, int page, int size) {}

    public record HistoryView(String action, LocalDateTime actedAt, String note, String actor) {}

    public record EmployeeBalance(long employeeId, String name, LocalDate hireDate, String department,
                                  Integer granted, Integer carried, Integer remaining, Boolean closed) {}

    public record DepartmentView(long departmentId, String name, int employees) {}

    public record Usage(String department, int month, long usedHours) {}

    public record ActionCount(String department, int month, String action, long count) {}

    public record Statistics(int year, List<Usage> usage, List<ActionCount> actions) {}

    public record SearchFilter(Long employeeId, Long departmentId, Long typeId, String status, LocalDate from,
                               LocalDate to, String sort, int page, int size) {}
}
