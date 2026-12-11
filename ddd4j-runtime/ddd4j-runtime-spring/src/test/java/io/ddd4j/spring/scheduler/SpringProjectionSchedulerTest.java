package io.ddd4j.spring.scheduler;

import org.junit.jupiter.api.Test;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.scheduling.Trigger;

import java.util.concurrent.ScheduledFuture;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class SpringProjectionSchedulerTest {
    @Test
    void stoppingCancelsEveryRegistrationWithTheSameName() {
        TaskScheduler delegate = mock(TaskScheduler.class);
        ScheduledFuture<?> first = mock(ScheduledFuture.class);
        ScheduledFuture<?> second = mock(ScheduledFuture.class);
        doReturn(first, second).when(delegate).schedule(any(Runnable.class), any(Trigger.class));
        SpringProjectionScheduler scheduler = new SpringProjectionScheduler(delegate);
        scheduler.start();
        scheduler.schedule("orders", "0 * * * * *", () -> {});
        scheduler.schedule("orders", "0 * * * * *", () -> {});
        scheduler.stop();
        scheduler.stop();
        verify(first).cancel(false);
        verify(second).cancel(false);
    }
}
