package cn.rvport.backend.task;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import cn.rvport.backend.config.RvPortAppMode;
import cn.rvport.backend.config.TaskSseBroadcastProperties;
import cn.rvport.backend.config.WorkerProperties;
import org.springframework.context.ApplicationListener;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;
import org.junit.jupiter.api.Test;

class TaskSseRedisConfigurationTests {

    private final TaskSseRedisConfiguration configuration = new TaskSseRedisConfiguration();

    @Test
    void apiCapableModesSubscribeToRedisBroadcasts() {
        assertThat(configuration.subscribes(RvPortAppMode.API)).isTrue();
        assertThat(configuration.subscribes(RvPortAppMode.COMBINED)).isTrue();
    }

    @Test
    void workerOnlyModeDoesNotSubscribeToRedisBroadcasts() {
        assertThat(configuration.subscribes(RvPortAppMode.WORKER)).isFalse();
        assertThat(configuration.subscribes(null)).isFalse();
    }

    @Test
    void starterSkipsDisabledWorkerOnlyAndAlreadyRunningContainers() {
        RedisMessageListenerContainer container = mock(RedisMessageListenerContainer.class);

        starter(container, false, RvPortAppMode.API).onApplicationEvent(null);
        starter(container, true, RvPortAppMode.WORKER).onApplicationEvent(null);
        when(container.isRunning()).thenReturn(true);
        starter(container, true, RvPortAppMode.API).onApplicationEvent(null);

        verify(container, never()).start();
    }

    @Test
    void starterStartsEligibleContainerAndContainsStartupFailure() {
        RedisMessageListenerContainer container = mock(RedisMessageListenerContainer.class);
        when(container.isRunning()).thenReturn(false);
        starter(container, true, RvPortAppMode.COMBINED).onApplicationEvent(null);
        verify(container).start();

        RedisMessageListenerContainer failing = mock(RedisMessageListenerContainer.class);
        when(failing.isRunning()).thenReturn(false);
        doThrow(new IllegalStateException("redis unavailable")).when(failing).start();
        starter(failing, true, RvPortAppMode.API).onApplicationEvent(null);
        verify(failing).start();
    }

    @Test
    void containerRegistersBothSubscribersWhenEnabledAndSubscribingMode() {
        RedisMessageListenerContainer container = configuration.taskSseRedisMessageListenerContainer(
                mock(org.springframework.data.redis.connection.RedisConnectionFactory.class),
                new TaskSseBroadcastProperties(true, "rvport", "tasks", "logs"),
                worker(RvPortAppMode.API),
                new com.fasterxml.jackson.databind.ObjectMapper(),
                new TaskSseBroadcastInstance(),
                mock(TaskEventRepository.class),
                mock(TaskSseBroker.class),
                mock(TaskLogEventRepository.class),
                mock(TaskLogSseBroker.class));

        org.assertj.core.api.Assertions.assertThat(container.isAutoStartup()).isFalse();
        var listenerTopics = (java.util.Map<org.springframework.data.redis.connection.MessageListener,
                java.util.Set<org.springframework.data.redis.listener.Topic>>)
                org.springframework.test.util.ReflectionTestUtils.getField(container, "listenerTopics");
        org.assertj.core.api.Assertions.assertThat(listenerTopics).hasSize(2);
        org.assertj.core.api.Assertions.assertThat(listenerTopics.values().stream()
                .flatMap(java.util.Set::stream)
                .map(topic -> ((ChannelTopic) topic).getTopic()))
                .containsExactlyInAnyOrder("rvport:tasks", "rvport:logs");
        org.assertj.core.api.Assertions.assertThat(listenerTopics.keySet())
                .anyMatch(listener -> listener instanceof TaskSseRedisSubscriber)
                .anyMatch(listener -> listener instanceof TaskLogSseRedisSubscriber);
    }

    @Test
    void containerSkipsListenerRegistrationWhenDisabledOrWorkerMode() {
        // enabled=false → 不注册
        RedisMessageListenerContainer disabled = configuration.taskSseRedisMessageListenerContainer(
                mock(org.springframework.data.redis.connection.RedisConnectionFactory.class),
                new TaskSseBroadcastProperties(false, "rvport", "tasks", "logs"),
                worker(RvPortAppMode.API),
                new com.fasterxml.jackson.databind.ObjectMapper(),
                new TaskSseBroadcastInstance(),
                mock(TaskEventRepository.class),
                mock(TaskSseBroker.class),
                mock(TaskLogEventRepository.class),
                mock(TaskLogSseBroker.class));
        var disabledTopics = (java.util.Map<?, ?>) org.springframework.test.util.ReflectionTestUtils
                .getField(disabled, "listenerTopics");
        org.assertj.core.api.Assertions.assertThat(disabledTopics).isEmpty();

        // WORKER 模式 → 不注册
        RedisMessageListenerContainer workerOnly = configuration.taskSseRedisMessageListenerContainer(
                mock(org.springframework.data.redis.connection.RedisConnectionFactory.class),
                new TaskSseBroadcastProperties(true, "rvport", "tasks", "logs"),
                worker(RvPortAppMode.WORKER),
                new com.fasterxml.jackson.databind.ObjectMapper(),
                new TaskSseBroadcastInstance(),
                mock(TaskEventRepository.class),
                mock(TaskSseBroker.class),
                mock(TaskLogEventRepository.class),
                mock(TaskLogSseBroker.class));
        var workerTopics = (java.util.Map<?, ?>) org.springframework.test.util.ReflectionTestUtils
                .getField(workerOnly, "listenerTopics");
        org.assertj.core.api.Assertions.assertThat(workerTopics).isEmpty();
    }

    private WorkerProperties worker(RvPortAppMode mode) {
        return new WorkerProperties(true, "worker", mode, 1, 4, 10, 60);
    }

    private ApplicationListener<ApplicationReadyEvent> starter(
            RedisMessageListenerContainer container,
            boolean enabled,
            RvPortAppMode mode
    ) {
        return configuration.taskSseRedisMessageListenerStarter(
                container,
                new TaskSseBroadcastProperties(enabled, "rvport", "tasks", "logs"),
                new WorkerProperties(true, "worker", mode, 1, 4, 10, 60));
    }
}
