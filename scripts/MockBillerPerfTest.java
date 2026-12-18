import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.LongAdder;

/**
 * Standalone Java Thread Pool performance benchmark for PayLink mock billers (Issue #21).
 * Target NFR: 100 payment requests/second sustained for 1 minute (6,000 requests total).
 *
 * Run directly on JDK 17+ without modifying pom.xml:
 *   java scripts/MockBillerPerfTest.java
 *
 * Examples:
 *   java scripts/MockBillerPerfTest.java --target topupnet --rps 100 --duration 60
 *   java scripts/MockBillerPerfTest.java --target electroco --meter-number 12345
 *   java scripts/MockBillerPerfTest.java --target electroco --payload-file electroco.json
 *   java scripts/MockBillerPerfTest.java --target aquaco --payload-file aquaco.xml --threads 400
 */
public class MockBillerPerfTest {

    public static void main(String[] args) throws Exception {
        Map<String, String> opts = parseArgs(args);

        String target = opts.getOrDefault("target", "topupnet").toLowerCase(Locale.ROOT);
        int rps = parsePositiveInt(opts.getOrDefault("rps", "100"), "rps");
        int durationSec = parsePositiveInt(opts.getOrDefault("duration", "60"), "duration");
        int threads = parsePositiveInt(opts.getOrDefault("threads", "128"), "threads");
        int timeoutMs = parsePositiveInt(opts.getOrDefault("timeout-ms", "10000"), "timeout-ms");
        String callbackUrl = opts.getOrDefault("callback-url", "http://localhost:8085/api/callbacks/topupnet");
        String apiKey = opts.get("api-key");
        String meterNumber = opts.getOrDefault("meter-number", "12345");
        String payloadFile = opts.get("payload-file");
        String reportFile = opts.get("report-file");

        String defaultBaseUrl;
        int defaultExpectedStatus;
        switch (target) {
            case "topupnet" -> {
                defaultBaseUrl = "http://localhost:9003";
                defaultExpectedStatus = 202;
            }
            case "electroco" -> {
                defaultBaseUrl = "http://localhost:9001";
                defaultExpectedStatus = 200;
            }
            case "aquaco" -> {
                defaultBaseUrl = "http://localhost:9002";
                defaultExpectedStatus = 200;
            }
            default -> {
                System.err.println("Unsupported --target: " + target + " (use: topupnet, electroco, aquaco)");
                System.exit(2);
                return;
            }
        }

        String baseUrl = stripTrailingSlash(opts.getOrDefault("base-url", defaultBaseUrl));
        int expectedStatus = parsePositiveInt(
                opts.getOrDefault("expected-status", String.valueOf(defaultExpectedStatus)),
                "expected-status"
        );

        String payloadTemplate = null;
        if (payloadFile != null && !payloadFile.isBlank()) {
            payloadTemplate = Files.readString(Path.of(payloadFile), StandardCharsets.UTF_8);
        } else if ("aquaco".equals(target)) {
            System.err.println("Target 'aquaco' requires --payload-file pointing to a valid SOAP XML template "
                    + "(supports {{PAYMENT_REF}} placeholder).");
            System.exit(2);
            return;
        } else if ("electroco".equals(target)) {
            System.out.println("Note: No --payload-file provided for electroco; "
                    + "benchmarking bill inquiry GET /api/v1/bills/" + meterNumber + " (from docs/mock-billers.md).");
        }

        if (1_000_000_000L / rps <= 0) {
            System.err.println("Unsupported --rps value: " + rps);
            System.exit(2);
            return;
        }

        int totalRequests = Math.multiplyExact(rps, durationSec);
        long intervalNanos = 1_000_000_000L / rps;
        String runId = String.valueOf(Instant.now().toEpochMilli());

        HttpClient client = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofMillis(timeoutMs))
                .build();

        ExecutorService workerPool = Executors.newFixedThreadPool(threads);
        ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor();
        CountDownLatch done = new CountDownLatch(totalRequests);

        long[] latenciesNs = new long[totalRequests];
        Arrays.fill(latenciesNs, -1L);
        AtomicInteger nextIndex = new AtomicInteger(0);
        LongAdder successCount = new LongAdder();
        LongAdder unexpectedStatusCount = new LongAdder();
        LongAdder errorCount = new LongAdder();
        ConcurrentHashMap<Integer, LongAdder> statusCounts = new ConcurrentHashMap<>();
        ConcurrentHashMap<String, LongAdder> errorTypes = new ConcurrentHashMap<>();
        AtomicReference<ScheduledFuture<?>> scheduledRef = new AtomicReference<>();

        final String template = payloadTemplate;
        final String topupApiKey = (apiKey != null && !apiKey.isBlank()) ? apiKey : null;

        System.out.printf(Locale.ROOT,
                "Starting benchmark: target=%s, baseUrl=%s, rps=%d, duration=%ds, totalRequests=%d, "
                        + "threads=%d, timeoutMs=%d, expectedStatus=%d, apiKey=%s%n",
                target, baseUrl, rps, durationSec, totalRequests, threads, timeoutMs, expectedStatus,
                topupApiKey != null ? "configured" : "none");

        long startWallNs = System.nanoTime();
        Instant startedAt = Instant.now();

        ScheduledFuture<?> future = scheduler.scheduleAtFixedRate(() -> {
            int idx = nextIndex.getAndIncrement();
            if (idx >= totalRequests) {
                ScheduledFuture<?> self = scheduledRef.get();
                if (self != null) {
                    self.cancel(false);
                }
                return;
            }
            String paymentRef = "PL-PERF-" + runId + "-" + (idx + 1);
            workerPool.execute(() -> {
                long reqStartNs = System.nanoTime();
                try {
                    HttpRequest request = buildRequest(
                            target, baseUrl, paymentRef, idx + 1, callbackUrl, topupApiKey,
                            meterNumber, template, timeoutMs
                    );
                    HttpResponse<Void> response = client.send(request, HttpResponse.BodyHandlers.discarding());
                    long elapsedNs = System.nanoTime() - reqStartNs;
                    latenciesNs[idx] = elapsedNs;

                    int code = response.statusCode();
                    statusCounts.computeIfAbsent(code, k -> new LongAdder()).increment();
                    if (code == expectedStatus) {
                        successCount.increment();
                    } else {
                        unexpectedStatusCount.increment();
                    }
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    errorCount.increment();
                    errorTypes.computeIfAbsent("InterruptedException", k -> new LongAdder()).increment();
                } catch (IOException ex) {
                    errorCount.increment();
                    String key = ex.getClass().getSimpleName();
                    errorTypes.computeIfAbsent(key, k -> new LongAdder()).increment();
                } catch (RuntimeException ex) {
                    errorCount.increment();
                    String key = ex.getClass().getSimpleName();
                    errorTypes.computeIfAbsent(key, k -> new LongAdder()).increment();
                } finally {
                    done.countDown();
                }
            });
        }, 0L, intervalNanos, TimeUnit.NANOSECONDS);
        scheduledRef.set(future);

        long maxWaitSec = durationSec + (timeoutMs / 1000L) + 30L;
        boolean finished = done.await(maxWaitSec, TimeUnit.SECONDS);
        long totalWallNs = System.nanoTime() - startWallNs;

        scheduler.shutdownNow();
        workerPool.shutdown();
        if (!workerPool.awaitTermination(15, TimeUnit.SECONDS)) {
            workerPool.shutdownNow();
        }

        double elapsedSec = totalWallNs / 1_000_000_000.0;
        long ok = successCount.sum();
        long badStatus = unexpectedStatusCount.sum();
        long errs = errorCount.sum();
        long completed = ok + badStatus + errs;
        long pending = totalRequests - completed;

        double achievedRps = elapsedSec > 0 ? completed / elapsedSec : 0.0;
        double successRate = totalRequests > 0 ? (ok * 100.0) / totalRequests : 0.0;
        double errorRate = totalRequests > 0 ? ((badStatus + errs + pending) * 100.0) / totalRequests : 100.0;

        long[] validLatencies = Arrays.stream(latenciesNs)
                .filter(v -> v >= 0L)
                .sorted()
                .toArray();

        String report = formatReport(
                target, baseUrl, startedAt, rps, durationSec, totalRequests, threads, expectedStatus,
                finished, elapsedSec, completed, ok, badStatus, errs, pending,
                achievedRps, successRate, errorRate, validLatencies, statusCounts, errorTypes
        );

        System.out.println(report);

        if (reportFile != null && !reportFile.isBlank()) {
            Path path = Path.of(reportFile);
            if (path.getParent() != null) {
                Files.createDirectories(path.getParent());
            }
            Files.writeString(path, report, StandardCharsets.UTF_8);
            System.out.println("Saved report to " + path.toAbsolutePath());
        }

        boolean passed = finished && achievedRps >= (rps * 0.95) && successRate >= 99.0;
        System.exit(passed ? 0 : 1);
    }

    private static HttpRequest buildRequest(
            String target,
            String baseUrl,
            String paymentRef,
            int seq,
            String callbackUrl,
            String apiKey,
            String meterNumber,
            String template,
            int timeoutMs
    ) {
        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .timeout(Duration.ofMillis(timeoutMs));

        if ("topupnet".equals(target)) {
            String phone = String.format(Locale.ROOT, "010%08d", seq % 100_000_000);
            String body = """
                    {
                      "paymentRef": "%s",
                      "phoneNumber": "%s",
                      "amount": 50.00,
                      "callbackUrl": "%s"
                    }
                    """.formatted(escapeJson(paymentRef), phone, escapeJson(callbackUrl));
            builder.uri(URI.create(baseUrl + "/api/v1/topups")).header("Content-Type", "application/json");
            if (apiKey != null && !apiKey.isBlank()) {
                builder.header("X-API-Key", apiKey);
            }
            return builder
                    .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                    .build();
        }

        if ("electroco".equals(target)) {
            if (template != null) {
                String body = template.replace("{{PAYMENT_REF}}", paymentRef);
                return builder
                        .uri(URI.create(baseUrl + "/api/v1/payments"))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                        .build();
            }
            return builder
                    .uri(URI.create(baseUrl + "/api/v1/bills/" + meterNumber))
                    .GET()
                    .build();
        }

        // aquaco
        String body = template.replace("{{PAYMENT_REF}}", paymentRef);
        return builder
                .uri(URI.create(baseUrl + "/ws/water"))
                .header("Content-Type", "text/xml; charset=utf-8")
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                .build();
    }

    private static String formatReport(
            String target,
            String baseUrl,
            Instant startedAt,
            int rps,
            int durationSec,
            int totalRequests,
            int threads,
            int expectedStatus,
            boolean finished,
            double elapsedSec,
            long completed,
            long ok,
            long badStatus,
            long errs,
            long pending,
            double achievedRps,
            double successRate,
            double errorRate,
            long[] validLatencies,
            ConcurrentHashMap<Integer, LongAdder> statusCounts,
            ConcurrentHashMap<String, LongAdder> errorTypes
    ) {
        StringBuilder sb = new StringBuilder();
        sb.append("\n=== PayLink Mock Biller Performance Benchmark ===\n");
        sb.append(String.format(Locale.ROOT, "Started (UTC):      %s%n", startedAt));
        sb.append(String.format(Locale.ROOT, "Target:             %s (%s)%n", target, baseUrl));
        sb.append(String.format(Locale.ROOT, "Configured Load:    %d req/s x %ds = %d requests (threads=%d)%n",
                rps, durationSec, totalRequests, threads));
        sb.append(String.format(Locale.ROOT, "Elapsed Time:       %.2f s (finished=%s)%n", elapsedSec, finished));
        sb.append(String.format(Locale.ROOT, "Achieved RPS:       %.2f req/s%n", achievedRps));
        sb.append(String.format(Locale.ROOT, "Completed:          %d / %d (pending=%d)%n",
                completed, totalRequests, pending));
        sb.append(String.format(Locale.ROOT, "Expected HTTP %d:  %d (%.2f%%)%n",
                expectedStatus, ok, successRate));
        sb.append(String.format(Locale.ROOT, "Unexpected Status:  %d%n", badStatus));
        sb.append(String.format(Locale.ROOT, "Transport Errors:   %d (total failure rate=%.2f%%)%n",
                errs, errorRate));

        if (validLatencies.length > 0) {
            double sumMs = 0.0;
            for (long v : validLatencies) {
                sumMs += v / 1_000_000.0;
            }
            double meanMs = sumMs / validLatencies.length;
            sb.append(String.format(Locale.ROOT, "Latency (ms):       min=%.2f | mean=%.2f | p50=%.2f | p95=%.2f | p99=%.2f | max=%.2f%n",
                    validLatencies[0] / 1_000_000.0,
                    meanMs,
                    percentileMs(validLatencies, 50.0),
                    percentileMs(validLatencies, 95.0),
                    percentileMs(validLatencies, 99.0),
                    validLatencies[validLatencies.length - 1] / 1_000_000.0));
        } else {
            sb.append("Latency (ms):       N/A (no HTTP responses received)\n");
        }

        sb.append("HTTP Status Map:    ").append(toSortedString(statusCounts)).append('\n');
        if (!errorTypes.isEmpty()) {
            sb.append("Error Breakdown:    ").append(toSortedString(errorTypes)).append('\n');
        }

        boolean passed = finished && achievedRps >= (rps * 0.95) && successRate >= 99.0;
        sb.append("Verdict:            ").append(passed ? "PASS" : "FAIL")
                .append(" (criteria: achieved RPS >= 95% of target and expected-status rate >= 99%)\n");
        return sb.toString();
    }

    private static double percentileMs(long[] sortedNs, double percentile) {
        int n = sortedNs.length;
        int idx = (int) Math.ceil((percentile / 100.0) * n) - 1;
        idx = Math.max(0, Math.min(n - 1, idx));
        return sortedNs[idx] / 1_000_000.0;
    }

    private static <K extends Comparable<K>> String toSortedString(Map<K, LongAdder> map) {
        TreeMap<K, Long> sorted = new TreeMap<>();
        map.forEach((k, v) -> sorted.put(k, v.sum()));
        return sorted.toString();
    }

    private static Map<String, String> parseArgs(String[] args) {
        Map<String, String> map = new HashMap<>();
        for (int i = 0; i < args.length; i++) {
            String arg = args[i];
            if (!arg.startsWith("--")) {
                continue;
            }
            String keyVal = arg.substring(2);
            int eq = keyVal.indexOf('=');
            if (eq >= 0) {
                map.put(keyVal.substring(0, eq), keyVal.substring(eq + 1));
            } else if (i + 1 < args.length && !args[i + 1].startsWith("--")) {
                map.put(keyVal, args[++i]);
            } else {
                map.put(keyVal, "true");
            }
        }
        return map;
    }

    private static int parsePositiveInt(String raw, String name) {
        int value = Integer.parseInt(raw.trim());
        if (value <= 0) {
            throw new IllegalArgumentException("--" + name + " must be > 0, got: " + value);
        }
        return value;
    }

    private static String stripTrailingSlash(String url) {
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }

    private static String escapeJson(String value) {
        return value.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}