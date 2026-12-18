package com.rigour.mall.customer.internal;

import java.time.Duration;
import java.time.Instant;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.stereotype.Component;

/** IDEA 连接 DEV 时按需只开 03 对账，不激活全局调度或其他领域的任务。 */
@Component
@Profile("dev")
final class ClubLocalLevelSync implements SmartInitializingSingleton, DisposableBean {
    private final Environment env;
    private final ClubLevelProgress progress;
    private ThreadPoolTaskScheduler scheduler;

    ClubLocalLevelSync(Environment env, ClubLevelProgress progress) {
        this.env = env;
        this.progress = progress;
    }

    @Override
    public void afterSingletonsInstantiated() {
        if (env.getProperty("mall.scheduling.enabled", Boolean.class, true)
                || !env.getProperty("mall.clubs.local-level-sync", Boolean.class, false)) return;
        scheduler = new ThreadPoolTaskScheduler();
        scheduler.setThreadNamePrefix("club-level-dev-");
        scheduler.initialize();
        scheduler.scheduleWithFixedDelay(progress::reconcile, Instant.now().plusSeconds(5), Duration.ofMinutes(1));
    }

    @Override
    public void destroy() {
        if (scheduler != null) scheduler.destroy();
    }
}
