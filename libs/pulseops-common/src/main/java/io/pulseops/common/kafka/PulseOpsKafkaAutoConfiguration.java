package io.pulseops.common.kafka;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.MeterRegistry;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.serialization.StringSerializer;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.kafka.DefaultKafkaConsumerFactoryCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.MicrometerConsumerListener;
import org.springframework.kafka.core.ProducerFactory;
import org.springframework.kafka.support.serializer.JsonSerializer;

import java.util.HashMap;
import java.util.Map;

@AutoConfiguration
@ConditionalOnClass({KafkaTemplate.class, ObjectMapper.class})
public class PulseOpsKafkaAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean(ProducerFactory.class)
    public ProducerFactory<String, Object> producerFactory(
            @Value("${spring.kafka.bootstrap-servers:localhost:9092}") String bootstrapServers,
            ObjectMapper objectMapper) {
        Map<String, Object> props = new HashMap<>();
        props.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
        props.put(ProducerConfig.ACKS_CONFIG, "all");
        props.put(ProducerConfig.ENABLE_IDEMPOTENCE_CONFIG, true);

        JsonSerializer<Object> valueSerializer = new JsonSerializer<>(objectMapper);
        valueSerializer.setAddTypeInfo(false);

        return new DefaultKafkaProducerFactory<>(props, new StringSerializer(), valueSerializer);
    }

    @Bean
    @ConditionalOnMissingBean(name = "kafkaTemplate")
    public KafkaTemplate<String, Object> kafkaTemplate(
            ProducerFactory<String, Object> producerFactory,
            @Value("${spring.kafka.template.observation-enabled:true}") boolean observationEnabled) {
        KafkaTemplate<String, Object> template = new KafkaTemplate<>(producerFactory);
        template.setObservationEnabled(observationEnabled);
        return template;
    }

    @Bean
    @ConditionalOnMissingBean(name = "outboxStringKafkaTemplate")
    public KafkaTemplate<String, String> outboxStringKafkaTemplate(
            @Value("${spring.kafka.bootstrap-servers:localhost:9092}") String bootstrapServers,
            @Value("${pulseops.outbox.kafka-timeout-ms:2000}") int kafkaTimeoutMs,
            @Value("${spring.kafka.template.observation-enabled:true}") boolean observationEnabled) {
        int safeTimeout = Math.max(500, kafkaTimeoutMs);
        Map<String, Object> props = new HashMap<>();
        props.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
        props.put(ProducerConfig.ACKS_CONFIG, "all");
        props.put(ProducerConfig.ENABLE_IDEMPOTENCE_CONFIG, true);
        props.put(ProducerConfig.MAX_BLOCK_MS_CONFIG, safeTimeout);
        props.put(ProducerConfig.REQUEST_TIMEOUT_MS_CONFIG, safeTimeout);
        props.put(ProducerConfig.DELIVERY_TIMEOUT_MS_CONFIG, safeTimeout + 1000);

        ProducerFactory<String, String> factory =
                new DefaultKafkaProducerFactory<>(props, new StringSerializer(), new StringSerializer());
        KafkaTemplate<String, String> template = new KafkaTemplate<>(factory);
        template.setObservationEnabled(observationEnabled);
        return template;
    }

    @Bean
    @ConditionalOnMissingBean
    public PulseOpsEventPublisher pulseOpsEventPublisher(KafkaTemplate<String, Object> kafkaTemplate) {
        return new PulseOpsEventPublisher(kafkaTemplate);
    }

    @Bean
    @ConditionalOnClass({DefaultKafkaConsumerFactoryCustomizer.class, MicrometerConsumerListener.class, MeterRegistry.class})
    public DefaultKafkaConsumerFactoryCustomizer pulseOpsKafkaConsumerMetricsCustomizer(
            ObjectProvider<MeterRegistry> meterRegistryProvider) {
        return consumerFactory -> meterRegistryProvider.ifAvailable(
                registry -> consumerFactory.addListener(new MicrometerConsumerListener<>(registry))
        );
    }
}
