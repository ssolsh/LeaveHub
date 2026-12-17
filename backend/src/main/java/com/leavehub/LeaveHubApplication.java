package com.leavehub;

import java.time.Clock;
import java.time.ZoneId;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

@SpringBootApplication
public class LeaveHubApplication {

    public static void main(String[] args) {
        SpringApplication.run(LeaveHubApplication.class, args);
    }

    /** 오늘 날짜 판단의 기준. 테스트에서는 고정된 시각으로 바꾼다. */
    @Bean
    Clock clock() {
        return Clock.system(ZoneId.of("Asia/Seoul"));
    }
}
