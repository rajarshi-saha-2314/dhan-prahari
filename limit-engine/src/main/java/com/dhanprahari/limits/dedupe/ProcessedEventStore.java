package com.dhanprahari.limits.dedupe;

import com.aerospike.client.AerospikeException;
import com.aerospike.client.Bin;
import com.aerospike.client.IAerospikeClient;
import com.aerospike.client.Key;
import com.aerospike.client.ResultCode;
import com.aerospike.client.policy.RecordExistsAction;
import com.aerospike.client.policy.WritePolicy;
import java.time.Duration;

/**
 * Event-id dedupe records in Aerospike set {@code processed_events} (TTL 24h).
 *
 * <p>{@link #tryClaim} is a CREATE_ONLY write: Aerospike guarantees only one writer can create a given key,
 * so of N deliveries of the same event exactly one gets {@code true}, even across consumer instances.
 */
public class ProcessedEventStore {

    private final IAerospikeClient client;
    private final String namespace;
    private final String set;
    private final WritePolicy claimPolicy;

    public ProcessedEventStore(IAerospikeClient client, String namespace, String set, Duration ttl) {
        this.client = client;
        this.namespace = namespace;
        this.set = set;
        this.claimPolicy = new WritePolicy(client.getWritePolicyDefault());
        this.claimPolicy.recordExistsAction = RecordExistsAction.CREATE_ONLY;
        this.claimPolicy.expiration = (int) ttl.toSeconds();
    }

    /** @return true if this caller is the first to claim {@code eventId}; false if it was already processed */
    public boolean tryClaim(String eventId) {
        try {
            client.put(claimPolicy, key(eventId), new Bin("at", System.currentTimeMillis()));
            return true;
        } catch (AerospikeException e) {
            if (e.getResultCode() == ResultCode.KEY_EXISTS_ERROR) {
                return false;
            }
            throw e;
        }
    }

    /** Undo a claim when handling failed, so the redelivered event is processed again. */
    public void unclaim(String eventId) {
        client.delete(null, key(eventId));
    }

    private Key key(String eventId) {
        return new Key(namespace, set, eventId);
    }
}
