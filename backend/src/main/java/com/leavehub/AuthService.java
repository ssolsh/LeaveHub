package com.leavehub;

import com.leavehub.Views.LoginUser;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;

@Service
public class AuthService {

    private record Account(LoginUser user, String hash) {}

    private final JdbcTemplate jdbc;
    private final FailurePoint failurePoint;
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();
    /** 없는 사번이어도 해시를 비교해 응답 시간으로 사번 존재 여부가 드러나지 않게 한다. */
    private final String dummyHash = encoder.encode("no-such-user");

    public AuthService(JdbcTemplate jdbc, FailurePoint failurePoint) {
        this.jdbc = jdbc;
        this.failurePoint = failurePoint;
    }

    /** FUNC-10 */
    public LoginUser login(long employeeId, String password) {
        Account account = find(employeeId);
        boolean matches = encoder.matches(password == null ? "" : password,
                account == null ? dummyHash : account.hash());
        if (account == null || !matches) {
            throw BizException.unauthorized("사번 또는 비밀번호가 올바르지 않습니다.");
        }
        return account.user();
    }

    public LoginUser user(long employeeId) {
        Account account = find(employeeId);
        if (account == null) {
            throw BizException.unauthorized("다시 로그인해 주세요.");
        }
        return account.user();
    }

    private Account find(long employeeId) {
        List<Account> found = jdbc.query(Sql.LOGIN, (rs, i) -> new Account(
                new LoginUser(rs.getLong("employee_id"), rs.getString("name"), rs.getString("role"),
                        rs.getLong("department_id"), failurePoint.enabled()),
                rs.getString("password_hash")), employeeId);
        return found.isEmpty() ? null : found.get(0);
    }
}
