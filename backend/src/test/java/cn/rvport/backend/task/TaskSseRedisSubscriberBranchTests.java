package cn.rvport.backend.task;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import cn.rvport.backend.config.TaskSseBroadcastProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.Message;

/** Redis 广播订阅器分支补齐：禁用开关、坏 payload、自发布过滤的另一半边。 */
class TaskSseRedisSubscriberBranchTests {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final TaskSseBroadcastProperties enabled = new TaskSseBroadcastProperties(
            true, "test:sse", "task-events", "task-log-events");
    private final TaskSseBroadcastProperties disabled = new TaskSseBroadcastProperties(
            false, "test:sse", "task-events", "task-log-events");
    private final TaskSseBroadcastInstance instance = new TaskSseBroadcastInstance();

    @Test
    void disabledFlagShortCircuitsBothSubscribersBeforeDeserialization() {
        TaskEventRepository repository = org.mockito.Mockito.mock(TaskEventRepository.class);
        TaskSseBroker broker = org.mockito.Mockito.mock(TaskSseBroker.class);
        TaskSseRedisSubscriber subscriber =
                new TaskSseRedisSubscriber(objectMapper, disabled, instance, repository, broker);
        subscriber.onMessage(messageBytes("not-json".getBytes(StandardCharsets.UTF_8)), null);
        verify(broker, never()).publish(any());

        TaskLogEventRepository logRepository = org.mockito.Mockito.mock(TaskLogEventRepository.class);
        TaskLogSseBroker logBroker = org.mockito.Mockito.mock(TaskLogSseBroker.class);
        TaskLogSseRedisSubscriber logSubscriber =
                new TaskLogSseRedisSubscriber(objectMapper, disabled, instance, logRepository, logBroker);
        logSubscriber.onMessage(messageBytes("not-json".getBytes(StandardCharsets.UTF_8)), null);
        verify(logBroker, never()).publish(any());
    }

    @Test
    void projectSubscriberDropsNullProjectIdAndNonPositiveEventId() throws Exception {
        TaskEventRepository repository = org.mockito.Mockito.mock(TaskEventRepository.class);
        TaskSseBroker broker = org.mockito.Mockito.mock(TaskSseBroker.class);
        TaskSseRedisSubscriber subscriber =
                new TaskSseRedisSubscriber(objectMapper, enabled, instance, repository, broker);

        subscriber.onMessage(message(new TaskSseBroadcastMessage(5L, null, UUID.randomUUID().toString())), null);
        subscriber.onMessage(message(new TaskSseBroadcastMessage(0L, UUID.randomUUID(), UUID.randomUUID().toString())), null);
        subscriber.onMessage(message(new TaskSseBroadcastMessage(-3L, UUID.randomUUID(), null)), null);

        verify(repository, never()).findByProjectIdAndId(any(), org.mockito.ArgumentMatchers.anyLong());
        verify(broker, never()).publish(any());
    }

    @Test
    void projectSubscriberPublishesEventWithNullPublisherField() throws Exception {
        TaskEventRepository repository = org.mockito.Mockito.mock(TaskEventRepository.class);
        TaskSseBroker broker = org.mockito.Mockito.mock(TaskSseBroker.class);
        TaskSseRedisSubscriber subscriber =
                new TaskSseRedisSubscriber(objectMapper, enabled, instance, repository, broker);
        TaskEventView event = taskEvent(9L);
        when(repository.findByProjectIdAndId(event.projectId(), event.id())).thenReturn(Optional.of(event));

        // publisherId 为 null → 不触发自发布过滤，照常入库查询并推送
        subscriber.onMessage(message(new TaskSseBroadcastMessage(event.id(), event.projectId(), null)), null);

        verify(broker).publish(event);
    }

    @Test
    void logSubscriberDropsNullTaskIdAndNonPositiveEventId() throws Exception {
        TaskLogEventRepository repository = org.mockito.Mockito.mock(TaskLogEventRepository.class);
        TaskLogSseBroker broker = org.mockito.Mockito.mock(TaskLogSseBroker.class);
        TaskLogSseRedisSubscriber subscriber =
                new TaskLogSseRedisSubscriber(objectMapper, enabled, instance, repository, broker);

        subscriber.onMessage(message(new TaskLogSseBroadcastMessage(4L, null, UUID.randomUUID().toString())), null);
        subscriber.onMessage(message(new TaskLogSseBroadcastMessage(-1L, UUID.randomUUID(), UUID.randomUUID().toString())), null);

        verify(repository, never()).findByTaskIdAndId(any(), org.mockito.ArgumentMatchers.anyLong());
        verify(broker, never()).publish(any());
    }

    @Test
    void logSubscriberDropsSamePublisherWithNullEventSourceFields() throws Exception {
        TaskLogEventRepository repository = org.mockito.Mockito.mock(TaskLogEventRepository.class);
        TaskLogSseBroker broker = org.mockito.Mockito.mock(TaskLogSseBroker.class);
        TaskLogSseRedisSubscriber subscriber =
                new TaskLogSseRedisSubscriber(objectMapper, enabled, instance, repository, broker);

        subscriber.onMessage(message(new TaskLogSseBroadcastMessage(6L, UUID.randomUUID(), instance.publisherId())), null);

        verify(repository, never()).findByTaskIdAndId(any(), org.mockito.ArgumentMatchers.anyLong());
        verify(broker, never()).publish(any());
    }

    @Test
    void projectSubscriberPublishesEventWithMissingRecordHalfBranch() throws Exception {
        TaskEventRepository repository = org.mockito.Mockito.mock(TaskEventRepository.class);
        TaskSseBroker broker = org.mockito.Mockito.mock(TaskSseBroker.class);
        TaskSseRedisSubscriber subscriber =
                new TaskSseRedisSubscriber(objectMapper, enabled, instance, repository, broker);
        TaskEventView event = taskEvent(11L);
        when(repository.findByProjectIdAndId(event.projectId(), event.id())).thenReturn(Optional.empty());

        subscriber.onMessage(message(new TaskSseBroadcastMessage(event.id(), event.projectId(), UUID.randomUUID().toString())), null);

        verify(repository).findByProjectIdAndId(event.projectId(), event.id());
        verify(broker, never()).publish(any());
    }

    @Test
    void logSubscriberWrapsDeserializationFailuresWithoutBrokerPublish() throws Exception {
        ObjectMapper failing = org.mockito.Mockito.mock(ObjectMapper.class);
        when(failing.readValue(any(byte[].class), org.mockito.ArgumentMatchers.eq(TaskLogSseBroadcastMessage.class)))
                .thenThrow(new com.fasterxml.jackson.core.JsonProcessingException("bad") { });
        TaskLogEventRepository repository = org.mockito.Mockito.mock(TaskLogEventRepository.class);
        TaskLogSseBroker broker = org.mockito.Mockito.mock(TaskLogSseBroker.class);
        TaskLogSseRedisSubscriber subscriber =
                new TaskLogSseRedisSubscriber(failing, enabled, instance, repository, broker);

        subscriber.onMessage(messageBytes("garbage".getBytes(StandardCharsets.UTF_8)), null);

        verify(repository, never()).findByTaskIdAndId(any(), org.mockito.ArgumentMatchers.anyLong());
        verify(broker, never()).publish(any());
    }

    private Message message(Object payload) throws Exception {
        return messageBytes(objectMapper.writeValueAsBytes(payload));
    }

    private Message messageBytes(byte[] body) {
        Message message = org.mockito.Mockito.mock(Message.class);
        when(message.getBody()).thenReturn(body);
        return message;
    }

    private TaskEventView taskEvent(long eventId) {
        return new TaskEventView(
                eventId,
                "evt_" + UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                "SOURCE_GIT_SYNC",
                TaskEventType.PROGRESS.value(),
                TaskStatus.RUNNING,
                50,
                "running",
                null,
                null,
                "source",
                TaskEventResource.empty(),
                List.of(),
                OffsetDateTime.now()
        );
    }
}
