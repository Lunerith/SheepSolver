package com.sheepsolver;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

/**
 * 项目启动类
 *
 * @author Lunerith
 * @since 1.0.0
 */

@SpringBootApplication
public class SheepSolverApplication {

    /**
     * 提供应用内共享的 JSON 解析器
     *
     * @return JSON 解析器
     */
    @Bean
    public ObjectMapper objectMapper() {
        return new ObjectMapper();
    }

    /**
     * 主方法
     *
     * @param args  启动参数
     */
    public static void main(String[] args) {
        SpringApplication app = new SpringApplication(SheepSolverApplication.class);
        app.setWebApplicationType(WebApplicationType.NONE);
        app.run(args);
    }
}
