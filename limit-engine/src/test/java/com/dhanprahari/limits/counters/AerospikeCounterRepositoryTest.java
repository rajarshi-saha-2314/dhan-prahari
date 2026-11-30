package com.dhanprahari.limits.counters;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.aerospike.client.AerospikeException;
import com.aerospike.client.IAerospikeClient;
import com.aerospike.client.Key;
import com.aerospike.client.Operation;
import com.aerospike.client.ResultCode;
import com.aerospike.client.policy.WritePolicy;
import com.dhanprahari.common.Channel;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.Test;

class AerospikeCounterRepositoryTest {

    private final WindowCalculator windows = new WindowCalculator(ZoneId.of("Asia/Kolkata"));

    @Test
    void refusesAWritePolicyThatRetries() {
        WritePolicy retrying = new WritePolicy();
        retrying.maxRetries = 2;

        assertThatThrownBy(() -> new AerospikeCounterRepository(mock(IAerospikeClient.class), "limits", "acct_counters",
                windows, retrying))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("maxRetries must be 0");
    }

    @Test
    void timeoutBecomesCounterStoreUnavailable() {
        IAerospikeClient client = mock(IAerospikeClient.class);
        when(client.operate(any(WritePolicy.class), any(Key.class), any(Operation[].class)))
                .thenThrow(new AerospikeException.Timeout(new WritePolicy(), true));
        WritePolicy policy = new WritePolicy();
        policy.maxRetries = 0;
        var repository = new AerospikeCounterRepository(client, "limits", "acct_counters", windows, policy);

        assertThatThrownBy(() -> repository.tryConsume("ACC1", Channel.UPI, 100L, List.of(), Instant.now()))
                .isInstanceOf(CounterStoreUnavailableException.class)
                .hasCauseInstanceOf(AerospikeException.Timeout.class);
    }

    @Test
    void hotKeyRejectionBecomesCounterStoreBusy() {
        IAerospikeClient client = mock(IAerospikeClient.class);
        when(client.operate(any(WritePolicy.class), any(Key.class), any(Operation[].class)))
                .thenThrow(new AerospikeException(ResultCode.KEY_BUSY));
        WritePolicy policy = new WritePolicy();
        policy.maxRetries = 0;
        var repository = new AerospikeCounterRepository(client, "limits", "acct_counters", windows, policy);

        assertThatThrownBy(() -> repository.tryConsume("ACC1", Channel.UPI, 100L, List.of(), Instant.now()))
                .isInstanceOf(CounterStoreBusyException.class);
    }
}
