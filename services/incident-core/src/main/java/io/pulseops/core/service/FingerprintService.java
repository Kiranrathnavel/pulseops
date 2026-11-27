package io.pulseops.core.service;

import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;

/**
 * Generates deterministic SHA-256 fingerprints from canonical alert attributes.
 */
@Service
public class FingerprintService {

    public String computeFingerprint(String source, String alertName, Map<String, String> labels) {
        String normalizedSource = source == null ? "" : source.trim().toLowerCase(Locale.ROOT);
        String normalizedName = alertName == null ? "" : alertName.trim();

        Map<String, String> sortedLabels = new TreeMap<>();
        if (labels != null) {
            labels.forEach((key, value) -> {
                if (key != null && !key.isBlank()) {
                    sortedLabels.put(key.trim(), value == null ? "" : value.trim());
                }
            });
        }

        String canonicalLabels = sortedLabels.entrySet().stream()
                .map(entry -> entry.getKey() + "=" + entry.getValue())
                .collect(Collectors.joining("&"));

        String input = normalizedSource + "|" + normalizedName + "|" + canonicalLabels;
        return sha256Hex(input);
    }

    private String sha256Hex(String input) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(input.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 algorithm unavailable", ex);
        }
    }
}
