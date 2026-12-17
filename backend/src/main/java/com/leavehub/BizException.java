package com.leavehub;

/** 업무 규칙 위반. RuntimeException이므로 @Transactional 메서드에서 던지면 전체 롤백된다. */
public class BizException extends RuntimeException {

    private final int status;

    private BizException(int status, String message) {
        super(message);
        this.status = status;
    }

    public int status() {
        return status;
    }

    static BizException badRequest(String message) {
        return new BizException(400, message);
    }

    static BizException unauthorized(String message) {
        return new BizException(401, message);
    }

    static BizException forbidden(String message) {
        return new BizException(403, message);
    }

    static BizException notFound(String message) {
        return new BizException(404, message);
    }

    static BizException conflict(String message) {
        return new BizException(409, message);
    }
}
