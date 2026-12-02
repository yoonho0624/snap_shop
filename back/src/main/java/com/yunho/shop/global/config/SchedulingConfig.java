package com.yunho.shop.global.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/** shop.scheduling.enabled=false면 스케줄러를 끈다 (테스트용). 설정이 없으면 켜짐 */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "shop.scheduling.enabled", havingValue = "true", matchIfMissing = true)
public class SchedulingConfig {
}