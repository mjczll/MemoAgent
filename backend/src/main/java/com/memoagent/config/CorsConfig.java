package com.memoagent.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class CorsConfig implements WebMvcConfigurer {

/**
 * 前端走 vite 代理（/api → localhost:8080），代理会原样转发浏览器的 Origin 头。
 * 手机等局域网设备访问时 Origin 是 http://10.x.x.x:5173 这类地址——
 * 不在白名单里 Spring 会对 POST 直接回 403（GET 不带 Origin 头所以浏览正常，
 * 表现为「手机上发消息/导入全部 403」）。私网三段必须放行。
 */
@Override
public void addCorsMappings(CorsRegistry registry) {
    registry.addMapping("/api/**")
            .allowedOriginPatterns(
                    "http://localhost:*",
                    "http://127.0.0.1:*",
                    "http://10.*:*",
                    "http://172.*:*",
                    "http://192.168.*:*")
            .allowedMethods("GET", "POST", "PUT", "DELETE", "OPTIONS")
            .allowedHeaders("*")
            .allowCredentials(true);
}
}
