package com.leavehub;

import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.ServletRequestBindingException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

/** 모든 오류를 {"message": "..."} 형식으로 응답한다. 내부 오류 내용은 로그에만 남긴다. */
@RestControllerAdvice(assignableTypes = ApiController.class)
public class ErrorHandler {

    private static final Logger log = LoggerFactory.getLogger(ErrorHandler.class);

    @ExceptionHandler(BizException.class)
    ResponseEntity<Map<String, String>> business(BizException e) {
        return body(e.status(), e.getMessage());
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class,
            MissingServletRequestParameterException.class})
    ResponseEntity<Map<String, String>> badInput(Exception e) {
        return body(400, "입력값을 확인해 주세요.");
    }

    /** 세션에 로그인 정보가 없을 때 */
    @ExceptionHandler(ServletRequestBindingException.class)
    ResponseEntity<Map<String, String>> notLoggedIn(ServletRequestBindingException e) {
        return body(401, "로그인이 필요합니다.");
    }

    @ExceptionHandler(RuntimeException.class)
    ResponseEntity<Map<String, String>> unexpected(RuntimeException e) {
        String state = DbErrors.sqlState(e);
        if (DbErrors.LOCK_TIMEOUT.equals(state) || DbErrors.DEADLOCK.equals(state)) {
            return body(503, "다른 처리가 진행 중입니다. 잠시 뒤 다시 시도해 주세요.");
        }
        if (state != null && state.startsWith("23")) {
            return body(409, "저장할 수 없는 값입니다. 새로고침한 뒤 다시 시도해 주세요.");
        }
        log.error("처리 중 오류가 발생해 롤백했습니다.", e);
        return body(500, "처리하지 못했습니다. 다시 시도해 주세요.");
    }

    private static ResponseEntity<Map<String, String>> body(int status, String message) {
        return ResponseEntity.status(status).body(Map.of("message", message));
    }
}
