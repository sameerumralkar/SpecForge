package dev.specbuilder.intel;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

/**
 * Repository scans run on their own small pool of low-priority threads (specforge.intel.scan-threads, 1 by default),
 * never on the threads that answer requests, so a large scan doesn't slow SpecForge down for anyone.
 */
@Configuration
@EnableConfigurationProperties(IntelProperties.class)
public class IntelConfig {

    @Bean(name = "repositoryScanExecutor", destroyMethod = "shutdown")
    public ThreadPoolTaskExecutor repositoryScanExecutor(IntelProperties properties) {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        int threads = Math.max(1, properties.getScanThreads());
        executor.setCorePoolSize(threads);
        executor.setMaxPoolSize(threads);
        executor.setQueueCapacity(100);
        executor.setThreadNamePrefix("repository-scan-");
        executor.setThreadPriority(Thread.MIN_PRIORITY);
        executor.setWaitForTasksToCompleteOnShutdown(false);
        executor.initialize();
        return executor;
    }

    /** Semantic analysis runs one at a time, on its own low-priority thread. */
    @Bean(name = "analysisExecutor", destroyMethod = "shutdown")
    public ThreadPoolTaskExecutor analysisExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(1);
        executor.setMaxPoolSize(1);
        executor.setQueueCapacity(10);
        executor.setThreadNamePrefix("semantic-analysis-");
        executor.setThreadPriority(Thread.MIN_PRIORITY);
        executor.initialize();
        return executor;
    }
}
