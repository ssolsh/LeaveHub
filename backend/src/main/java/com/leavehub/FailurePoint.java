package com.leavehub;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** 롤백 시연용. LEAVEHUB_DEMO=true일 때만, 요청한 스레드의 승인 처리 중간에 오류를 일으킨다. */
@Component
public class FailurePoint {

    private final boolean enabled;
    private final ThreadLocal<Boolean> armed = ThreadLocal.withInitial(() -> false);

    public FailurePoint(@Value("${leavehub.demo:false}") boolean enabled) {
        this.enabled = enabled;
    }

    public boolean enabled() {
        return enabled;
    }

    void arm(boolean value) {
        armed.set(enabled && value);
    }

    void clear() {
        armed.remove();
    }

    void afterDeduct() {
        if (armed.get()) {
            throw new IllegalStateException("시연용 강제 오류: 잔여 차감 후, 이력 저장 전");
        }
    }
}
