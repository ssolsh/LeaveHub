package com.leavehub;

import java.sql.SQLException;
import java.util.function.Supplier;

/** PostgreSQL 오류 코드 처리 */
final class DbErrors {

    static final String DEADLOCK = "40P01";
    static final String LOCK_TIMEOUT = "55P03";
    private static final int MAX_RETRIES = 3;

    private DbErrors() {}

    static String sqlState(Throwable error) {
        for (Throwable t = error; t != null; t = t.getCause()) {
            if (t instanceof SQLException sql && sql.getSQLState() != null) {
                return sql.getSQLState();
            }
        }
        return null;
    }

    /** 교착 상태로 중단된 트랜잭션을 처음부터 최대 3회 다시 실행한다. 트랜잭션 밖에서 호출해야 한다. */
    static <T> T retryOnDeadlock(Supplier<T> transaction) {
        for (int attempt = 0; ; attempt++) {
            try {
                return transaction.get();
            } catch (RuntimeException e) {
                if (attempt >= MAX_RETRIES || !DEADLOCK.equals(sqlState(e))) {
                    throw e;
                }
            }
        }
    }

    static void retryOnDeadlock(Runnable transaction) {
        retryOnDeadlock(() -> {
            transaction.run();
            return null;
        });
    }
}
