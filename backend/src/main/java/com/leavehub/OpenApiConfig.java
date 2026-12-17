package com.leavehub;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.responses.ApiResponse;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Swagger(OpenAPI) 명세 설정 */
@Configuration
public class OpenApiConfig {

    @Bean
    OpenAPI leaveHubApi() {
        return new OpenAPI().info(new Info()
                .title("LeaveHub API")
                .version("v2")
                .description("휴가 신청·승인·정산 API. 로그인 API를 먼저 실행하면 나머지 API를 바로 시험할 수 있다. "
                        + "오류는 모두 {\"message\": \"이유\"} 형식이다."));
    }

    /** ErrorHandler가 공통으로 돌려주는 오류를 모든 API에 표시한다. */
    @Bean
    OpenApiCustomizer commonErrors() {
        Map<String, String> errors = new LinkedHashMap<>();
        errors.put("400", "입력값 오류");
        errors.put("401", "로그인 필요 또는 로그인 실패");
        errors.put("403", "권한 없음");
        errors.put("404", "대상 없음");
        errors.put("409", "업무 규칙 위반. 데이터는 바뀌지 않는다.");
        errors.put("500", "처리 중 오류. 전체 롤백된다.");
        errors.put("503", "잠금 대기 5초 초과 또는 교착 상태. 전체 롤백된다.");
        return api -> api.getPaths().values().forEach(path -> path.readOperations().forEach(operation ->
                errors.forEach((code, description) -> operation.getResponses()
                        .addApiResponse(code, new ApiResponse().description(description)))));
    }
}
