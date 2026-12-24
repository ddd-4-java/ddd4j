import io.ddd4j.cache.CacheKit;
import io.ddd4j.cache.local.CaffeineCache;
import io.ddd4j.core.cache.CacheConfig;
import io.ddd4j.mq.delivery.MQDeliveryPolicy;
import io.ddd4j.mq.delivery.MQOutboxDispatchResult;
import io.ddd4j.mq.delivery.MQOutboxRecord;
import io.ddd4j.mq.delivery.MQOutboxStore;
import io.ddd4j.mq.delivery.MQOutboxDispatcher;
import io.ddd4j.web.core.context.WebContextScope;
import io.ddd4j.web.core.context.WebRequestContext;
import io.ddd4j.web.core.context.WebRequestContextFactory;
import io.ddd4j.web.core.context.WebRequestData;
import io.ddd4j.web.core.idempotency.CacheIdempotencyGuard;
import io.ddd4j.web.core.idempotency.IdempotencyLease;
import io.ddd4j.web.core.error.WebError;
import io.ddd4j.web.error.WebErrorResponseBuilder;

import java.io.BufferedReader;
import java.io.FileReader;
import java.lang.management.ManagementFactory;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/** Standalone CI benchmark harness for the three release performance scenarios. */
public final class ReleasePerformanceHarness {
    private ReleasePerformanceHarness() {
    }

    private static final class MemoryOutboxStore implements MQOutboxStore {
        private final List<MQOutboxRecord> pending = new ArrayList<>();
        private int publishedCount;

        MemoryOutboxStore(int batchSize, Instant now) {
            for (int i = 0; i < batchSize; i++) {
                pending.add(MQOutboxRecord.pending("m-" + i, "orders.created", "{\"id\":" + i + "}",
                        Collections.singletonMap("source", "benchmark"), now));
            }
        }

        @Override
        public void append(MQOutboxRecord record) {
            pending.add(record);
        }

        @Override
        public List<MQOutboxRecord> claim(String leaseOwner, Instant now, int limit, MQDeliveryPolicy policy) {
            List<MQOutboxRecord> claimed = new ArrayList<>(pending);
            pending.clear();
            return claimed;
        }

        @Override
        public boolean markPublished(String messageId, String leaseOwner, Instant publishedAt) {
            publishedCount++;
            return true;
        }

        @Override
        public boolean reschedule(String messageId, String leaseOwner, Instant failedAt, String lastError,
                                  MQDeliveryPolicy policy) {
            return true;
        }

        @Override
        public boolean replay(String messageId, Instant availableAt) {
            return true;
        }
    }

    private static long rssBytes() {
        try (BufferedReader reader = new BufferedReader(new FileReader("/proc/self/status"))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.startsWith("VmRSS:")) {
                    return Long.parseLong(line.replaceAll("[^0-9]", "").trim()) * 1024L;
                }
            }
        } catch (Exception ignored) {
            // Fall back to heap usage when /proc is unavailable.
        }
        return ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed();
    }

    public static void main(String[] args) throws Exception {
        String scenario = args[0];
        int warmup = Integer.parseInt(args[1]);
        int measurements = Integer.parseInt(args[2]);
        int batchSize = Integer.parseInt(args[3]);
        int total = warmup + measurements;
        double[] durationsMillis = new double[measurements];
        long sink = 0L;
        long peakRss = 0L;
        Instant now = Instant.parse("2026-12-24T00:00:00Z");

        MQDeliveryPolicy policy = MQDeliveryPolicy.productionDefault();
        CacheConfig config = CacheConfig.builder("bench-idempotency")
                .maximumSize(100000).expireAfterWriteSeconds(300).build();
        String cacheName = "bench-idempotency-" + System.nanoTime();
        CaffeineCache<String, Object> cache = CaffeineCache.create(config);
        CacheIdempotencyGuard guard = new CacheIdempotencyGuard(cacheName);
        // Register through the public facade.
        registerCache(cacheName, cache);
        WebRequestContextFactory webFactory = new WebRequestContextFactory();
        WebErrorResponseBuilder responseBuilder = WebErrorResponseBuilder.defaults();

        int counter = 0;
        for (int i = 0; i < total; i++) {
            long start = System.nanoTime();
            if ("mq-outbox-dispatch".equals(scenario)) {
                MemoryOutboxStore store = new MemoryOutboxStore(batchSize, now);
                MQOutboxDispatcher dispatcher = new MQOutboxDispatcher(store, record -> { }, policy);
                MQOutboxDispatchResult result = dispatcher.dispatch("bench-instance", batchSize, now);
                sink += result.published() + store.publishedCount;
            } else if ("idempotency-lease".equals(scenario)) {
                for (int j = 0; j < batchSize; j++) {
                    counter++;
                    String key = "lease-" + counter;
                    Optional<IdempotencyLease> lease =
                            guard.acquireLease(key, Duration.ofMinutes(1));
                    if (!lease.isPresent()) {
                        throw new IllegalStateException("expected lease acquisition");
                    }
                    if ((counter & 1L) == 0L) {
                        guard.complete(lease.get());
                    } else {
                        guard.release(lease.get());
                    }
                    sink += lease.get().key().length();
                }
            } else if ("web-request-contract".equals(scenario)) {
                for (int j = 0; j < batchSize; j++) {
                    counter++;
                    WebRequestData data = new WebRequestData("req-" + counter, "trace-" + counter,
                            "tenant-1", "Bearer contract-token", Locale.SIMPLIFIED_CHINESE,
                            "203.0.113.1, 10.0.0.1", null, "10.0.0.2", "post", "/api/v1/orders");
                    WebRequestContext context = webFactory.create(data);
                    try (WebContextScope scope = WebContextScope.open(context)) {
                        Object ok = io.ddd4j.core.api.R.ok("ok", context.requestId());
                        Object err = responseBuilder.toResponse(new WebError(409, "ORDER_CONFLICT", "conflict", context.path()));
                        sink += ok.hashCode() + err.hashCode() + context.path().length();
                    }
                }
            } else {
                throw new IllegalArgumentException("unknown scenario: " + scenario);
            }
            long elapsedNs = System.nanoTime() - start;
            if (i >= warmup) {
                durationsMillis[i - warmup] = elapsedNs / 1_000_000.0d;
            }
            peakRss = Math.max(peakRss, rssBytes());
        }
        unregisterCache(cacheName);
        if (sink == 0L) {
            throw new IllegalStateException("unexpected zero benchmark checksum");
        }
        java.util.Arrays.sort(durationsMillis);
        double sum = 0d;
        for (double value : durationsMillis) {
            sum += value;
        }
        double meanMs = sum / durationsMillis.length;
        int p95Index = Math.max(0, (int) Math.ceil(0.95d * durationsMillis.length) - 1);
        double p95 = durationsMillis[p95Index];
        double throughput = batchSize * 1000.0d / meanMs;
        double rssMb = peakRss / (1024.0d * 1024.0d);
        String runtime = System.getProperty("java.version");
        System.out.printf(Locale.ROOT,
                "{\"p95Millis\":%.6f,\"throughputPerSecond\":%.4f,\"rssMegabytes\":%.3f,\"javaVersion\":\"%s\"}%n",
                p95, throughput, rssMb, runtime);
    }

    private static void registerCache(String name, CaffeineCache<String, Object> cache) {
        CacheKit.register(name, cache);
    }

    private static void unregisterCache(String name) {
        CacheKit.unregister(name);
    }
}
