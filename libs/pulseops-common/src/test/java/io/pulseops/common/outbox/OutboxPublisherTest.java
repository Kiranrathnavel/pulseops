package io.pulseops.common.outbox;

import io.pulseops.common.outbox.OutboxPublisher.PendingOutboxRow;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OutboxPublisherTest {

    @Mock
    private JdbcTemplate jdbcTemplate;

    @Mock
    private TransactionTemplate transactionTemplate;

    @Mock
    private KafkaTemplate<String, String> kafkaTemplate;

    @Test
    @SuppressWarnings("unchecked")
    void publishesPendingRowAndMarksFailureRetriesCleanly() {
        Instant now = Instant.parse("2026-11-28T15:00:00Z");
        OutboxPublisher publisher = new OutboxPublisher(
                jdbcTemplate,
                transactionTemplate,
                kafkaTemplate,
                100,
                2,
                1000L,
                Clock.fixed(now, ZoneOffset.UTC)
        );

        doAnswer(inv -> {
            Consumer<TransactionStatus> cb = inv.getArgument(0);
            cb.accept(mock(TransactionStatus.class));
            return null;
        }).when(transactionTemplate).executeWithoutResult(any());

        UUID successId = UUID.randomUUID();
        PendingOutboxRow okRow = new PendingOutboxRow(successId, "alert.raw", "fp-1", "{\"ok\":true}", 0);

        when(jdbcTemplate.query(anyString(), any(RowMapper.class), anyInt())).thenReturn(List.of(okRow));
        when(kafkaTemplate.send("alert.raw", "fp-1", "{\"ok\":true}"))
                .thenReturn(CompletableFuture.completedFuture(mock(SendResult.class)));

        publisher.publishPendingBatch();

        verify(jdbcTemplate).update(
                org.mockito.ArgumentMatchers.contains("status = 'PUBLISHED'"),
                eq(Timestamp.from(now)),
                eq(successId)
        );

        UUID failId = UUID.randomUUID();
        PendingOutboxRow failRow = new PendingOutboxRow(failId, "alert.raw", "fp-2", "{}", 1);
        when(jdbcTemplate.query(anyString(), any(RowMapper.class), anyInt())).thenReturn(List.of(failRow));
        when(kafkaTemplate.send("alert.raw", "fp-2", "{}"))
                .thenReturn(CompletableFuture.failedFuture(new IllegalStateException("Kafka offline")));

        publisher.publishPendingBatch();

        verify(jdbcTemplate).update(
                org.mockito.ArgumentMatchers.contains("retry_count = ?, status = ?"),
                eq(2),
                eq("FAILED"),
                anyString(),
                eq(Timestamp.from(now)),
                eq(failId)
        );
    }
}
