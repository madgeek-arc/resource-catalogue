package gr.uoa.di.madgik.resourcecatalogue.controllers.registry.sqaaas;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.ThreadPoolExecutor;

/**
 * Executor for SQA assessments. An assessment polls its pipeline for up to half an hour, so it runs on its own
 * small, bounded pool and never occupies the threads of the shared application executor. When the pool and its
 * queue are full, a new assessment is rejected with a {@code TaskRejectedException}.
 */
@Configuration
public class SqaaasExecutorConfig {

    public static final String SQA_EXECUTOR = "sqaExecutor";

    @Bean(name = SQA_EXECUTOR, defaultCandidate = false)
    public ThreadPoolTaskExecutor sqaExecutor(@Value("${catalogue.sqa.executor.pool-size:2}") int poolSize,
                                              @Value("${catalogue.sqa.executor.queue-capacity:20}") int queueCapacity) {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(poolSize);
        executor.setMaxPoolSize(poolSize);
        executor.setQueueCapacity(queueCapacity);
        executor.setThreadNamePrefix("sqa-");
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.AbortPolicy());
        // assessments can run for half an hour; shutdown must not wait for them
        executor.setWaitForTasksToCompleteOnShutdown(false);
        return executor;
    }
}
