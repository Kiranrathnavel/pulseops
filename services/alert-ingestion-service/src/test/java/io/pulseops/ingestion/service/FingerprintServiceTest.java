package io.pulseops.ingestion.service;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class FingerprintServiceTest {

    private final FingerprintService fingerprintService = new FingerprintService();

    @Test
    void computesSameFingerprintRegardlessOfLabelInsertionOrder() {
        Map<String, String> labelsA = new LinkedHashMap<>();
        labelsA.put("service", "payments-api");
        labelsA.put("env", "prod");

        Map<String, String> labelsB = new LinkedHashMap<>();
        labelsB.put("env", "prod");
        labelsB.put("service", "payments-api");

        String fpA = fingerprintService.computeFingerprint("Prometheus", "HighErrorRate", labelsA);
        String fpB = fingerprintService.computeFingerprint("prometheus ", "HighErrorRate", labelsB);

        assertThat(fpA).hasSize(64).isEqualTo(fpB);
    }

    @Test
    void computesDistinctFingerprintWhenLabelsDiffer() {
        String fpProd = fingerprintService.computeFingerprint("prometheus", "HighErrorRate", Map.of("env", "prod"));
        String fpStaging = fingerprintService.computeFingerprint("prometheus", "HighErrorRate", Map.of("env", "staging"));

        assertThat(fpProd).isNotEqualTo(fpStaging);
    }
}
