package com.dhanprahari.limits;

import com.aerospike.client.AerospikeClient;
import com.aerospike.client.AerospikeException;
import com.aerospike.client.policy.ClientPolicy;
import java.time.Duration;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.DockerImageName;
import org.testcontainers.utility.MountableFile;

/**
 * One real Aerospike container shared by all ITs in the JVM (singleton pattern: started once, removed by
 * Testcontainers' reaper at exit). Same image tag and namespace config as infra/docker-compose, so tests
 * exercise exactly what dev runs. Each test uses its own account ids, so tests do not interfere.
 */
public abstract class AerospikeTestSupport {

    protected static final GenericContainer<?> AEROSPIKE =
            new GenericContainer<>(DockerImageName.parse("aerospike/aerospike-server:8.1.2.6"))
                    .withCopyFileToContainer(
                            MountableFile.forHostPath("../infra/aerospike/aerospike.lite.conf"),
                            "/opt/dhanprahari/aerospike.conf")
                    .withCommand("--config-file", "/opt/dhanprahari/aerospike.conf")
                    .withExposedPorts(3000)
                    .waitingFor(Wait.forLogMessage(".*service ready: soon there will be cake!.*", 1)
                            .withStartupTimeout(Duration.ofSeconds(120)));

    static {
        AEROSPIKE.start();
        awaitClientCanConnect();
    }

    /**
     * The "service ready" log line can precede the node accepting clients by a few hundred ms
     * ("Node ... is not yet fully initialized"), so wait until a real client connects. Without this,
     * whichever IT runs first can fail depending on test order and machine speed (seen on CI).
     */
    private static void awaitClientCanConnect() {
        long deadline = System.nanoTime() + Duration.ofSeconds(30).toNanos();
        while (true) {
            try (AerospikeClient probe = new AerospikeClient(new ClientPolicy(), aerospikeHost(), aerospikePort())) {
                return;
            } catch (AerospikeException e) {
                if (System.nanoTime() > deadline) {
                    throw new IllegalStateException("Aerospike container never accepted clients", e);
                }
                try {
                    Thread.sleep(200);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException(interrupted);
                }
            }
        }
    }

    protected static String aerospikeHost() {
        return AEROSPIKE.getHost();
    }

    protected static int aerospikePort() {
        return AEROSPIKE.getMappedPort(3000);
    }

    @DynamicPropertySource
    static void aerospikeProperties(DynamicPropertyRegistry registry) {
        registry.add("limits.aerospike.host", AerospikeTestSupport::aerospikeHost);
        registry.add("limits.aerospike.port", AerospikeTestSupport::aerospikePort);
    }
}
