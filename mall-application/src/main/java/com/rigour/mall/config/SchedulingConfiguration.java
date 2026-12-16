package com.rigour.mall.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/** 本机连接共享开发库时，可关闭调度，仅由开发机执行后台任务。 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "mall.scheduling.enabled", havingValue = "true", matchIfMissing = true)
@EnableScheduling
class SchedulingConfiguration {}
