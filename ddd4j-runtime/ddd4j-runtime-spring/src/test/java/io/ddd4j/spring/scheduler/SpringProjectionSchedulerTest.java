package io.ddd4j.spring.scheduler;

import org.junit.jupiter.api.Test;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.scheduling.Trigger;

import java.util.concurrent.ScheduledFuture;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * 验证停止同名投影时取消该名称下的所有调度注册。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
class SpringProjectionSchedulerTest {
    /**
     * 停止任务时取消所有同名注册。
     */
    @Test
    void stoppingCancelsEveryRegistrationWithTheSameName() {
        TaskScheduler delegate = mock(TaskScheduler.class);
        ScheduledFuture<?> first = mock(ScheduledFuture.class);
        ScheduledFuture<?> second = mock(ScheduledFuture.class);
        doReturn(first, second).when(delegate).schedule(any(Runnable.class), any(Trigger.class));
        SpringProjectionScheduler scheduler = new SpringProjectionScheduler(delegate);
        scheduler.start();
        scheduler.schedule("orders", "0 * * * * *", () -> {
        });
        scheduler.schedule("orders", "0 * * * * *", () -> {
        });
        scheduler.stop();
        scheduler.stop();
        verify(first).cancel(false);
        verify(second).cancel(false);
    }
}
