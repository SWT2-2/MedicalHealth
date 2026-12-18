package com.neusoft.cloudclinic.ai.metrics;

import com.neusoft.cloudclinic.ai.domain.AiCallMode;
import com.neusoft.cloudclinic.ai.domain.AiCallStatus;
import com.neusoft.cloudclinic.ai.domain.AiScenario;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Real business counter for AI invocations.
 *
 * <p>Every completed scenario invocation and every deterministic degraded tool run increments
 * {@code cloudclinic.ai.calls}, which the Prometheus registry exports as
 * {@code cloudclinic_ai_calls_total{scenario,mode,status}}. The tag values are the real
 * {@link AiScenario}, {@link AiCallMode} and {@link AiCallStatus} of the finished call, so the
 * Grafana overview can compute the true degraded rate instead of a placeholder.</p>
 *
 * <p>Callers that legitimately run without a meter registry (unit tests, {@code @DataJpaTest}
 * slices) obtain {@link #noop()} through an {@code ObjectProvider} so the recording call sites
 * stay unconditional and no test has to be modified.</p>
 */
@Component
public class AiMetricsRecorder {

    /** Micrometer name; the Prometheus registry exports it as {@code cloudclinic_ai_calls_total}. */
    static final String CALLS_METRIC = "cloudclinic.ai.calls";

    static final String UNKNOWN = "UNKNOWN";

    private final MeterRegistry meterRegistry;

    @Autowired
    public AiMetricsRecorder(MeterRegistry meterRegistry) {
        this.meterRegistry = meterRegistry;
    }

    /**
     * No-op variant used by {@link #noop()}. It is never a Spring bean: the annotated public
     * constructor above is the one the container uses.
     */
    private AiMetricsRecorder() {
        this.meterRegistry = null;
    }

    /** A recorder that drops every increment; used when no {@link MeterRegistry} is available. */
    public static AiMetricsRecorder noop() {
        return new AiMetricsRecorder();
    }

    /**
     * Increments the AI call counter for one finished invocation.
     *
     * @param scenario the business scenario, may be {@code null}
     * @param mode the execution mode that served the call, may be {@code null}
     * @param status the terminal call status, may be {@code null}
     */
    public void record(AiScenario scenario, AiCallMode mode, AiCallStatus status) {
        if (meterRegistry == null) {
            return;
        }
        Counter counter = Counter.builder(CALLS_METRIC)
                .description("AI scenario invocations by scenario, execution mode and terminal status")
                .tag("scenario", tagValue(scenario))
                .tag("mode", tagValue(mode))
                .tag("status", tagValue(status))
                .register(meterRegistry);
        counter.increment();
    }

    private String tagValue(Enum<?> value) {
        return value == null ? UNKNOWN : value.name();
    }
}
