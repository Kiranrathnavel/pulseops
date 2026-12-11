package io.pulseops.audit.config;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.hibernate.cfg.AvailableSettings;
import org.hibernate.type.descriptor.WrapperOptions;
import org.hibernate.type.descriptor.java.JavaType;
import org.hibernate.type.format.FormatMapper;
import org.hibernate.type.format.jackson.JacksonJsonFormatMapper;
import org.springframework.boot.autoconfigure.orm.jpa.HibernatePropertiesCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Ensures Hibernate JSONB columns deserialize strictly into standard JDK collections instead of
 * optional Jackson SPI types (such as Scala maps pulled in by test broker dependencies).
 */
@Configuration
public class AuditJsonConfig {

    @Bean
    public HibernatePropertiesCustomizer auditHibernateJsonFormatMapperCustomizer(ObjectMapper objectMapper) {
        FormatMapper formatMapper = createSafeFormatMapper(objectMapper);
        return properties -> properties.put(AvailableSettings.JSON_FORMAT_MAPPER, formatMapper);
    }

    public static FormatMapper createSafeFormatMapper(ObjectMapper objectMapper) {
        JacksonJsonFormatMapper delegate = new JacksonJsonFormatMapper(objectMapper);
        return new FormatMapper() {
            @Override
            @SuppressWarnings("unchecked")
            public <T> T fromString(CharSequence charSequence, JavaType<T> javaType, WrapperOptions wrapperOptions) {
                if (charSequence == null) {
                    return null;
                }
                if (Map.class.isAssignableFrom(javaType.getJavaTypeClass())) {
                    try {
                        JsonNode root = objectMapper.readTree(charSequence.toString());
                        return (root == null || root.isNull()) ? null : (T) toJavaMap(root);
                    } catch (JsonProcessingException ex) {
                        throw new IllegalStateException("Failed to deserialize audit JSONB payload", ex);
                    }
                }
                return delegate.fromString(charSequence, javaType, wrapperOptions);
            }

            @Override
            public <T> String toString(T value, JavaType<T> javaType, WrapperOptions wrapperOptions) {
                if (value == null) {
                    return null;
                }
                if (javaType.getJavaTypeClass() != null && Map.class.isAssignableFrom(javaType.getJavaTypeClass())) {
                    try {
                        return objectMapper.writeValueAsString(value);
                    } catch (JsonProcessingException ex) {
                        throw new IllegalStateException("Failed to serialize audit JSONB payload", ex);
                    }
                }
                return delegate.toString(value, javaType, wrapperOptions);
            }
        };
    }

    public static Map<String, Object> toJavaMap(JsonNode node) {
        if (node == null || !node.isObject()) {
            return Map.of();
        }
        Map<String, Object> map = new LinkedHashMap<>();
        for (Map.Entry<String, JsonNode> entry : node.properties()) {
            map.put(entry.getKey(), toJavaValue(entry.getValue()));
        }
        return map;
    }

    private static Object toJavaValue(JsonNode node) {
        if (node == null || node.isNull()) {
            return null;
        }
        if (node.isObject()) {
            return toJavaMap(node);
        }
        if (node.isArray()) {
            List<Object> list = new ArrayList<>(node.size());
            node.forEach(item -> list.add(toJavaValue(item)));
            return list;
        }
        if (node.isBoolean()) {
            return node.booleanValue();
        }
        if (node.isNumber()) {
            return node.numberValue();
        }
        return node.asText();
    }
}
