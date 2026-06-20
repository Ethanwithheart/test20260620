package com.bank.teller.stream.config;

import com.bank.teller.stream.aggregator.MenuClickAggregator;
import com.bank.teller.stream.aggregator.MenuJumpAnalyzer;
import com.bank.teller.stream.aggregator.TransactionCounter;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.kafka.common.serialization.Serdes;
import org.apache.kafka.streams.KafkaStreams;
import org.apache.kafka.streams.StreamsBuilder;
import org.apache.kafka.streams.Topology;
import org.apache.kafka.streams.kstream.Consumed;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.KafkaStreamsConfiguration;

/**
 * Streams Topology 装配
 * <p>
 * 将三个 Processor 组装到拓扑中：
 * - teller-menu-clicks  → MenuClickAggregator
 * - teller-transactions → TransactionCounter
 * - teller-menu-jumps   → MenuJumpAnalyzer
 */
@Configuration
public class StreamTopologyConfig {
    private static final Logger log = LoggerFactory.getLogger(StreamTopologyConfig.class);

    public static final String TOPIC_MENU_CLICKS = "teller-menu-clicks";
    public static final String TOPIC_TRANSACTIONS = "teller-transactions";
    public static final String TOPIC_MENU_JUMPS = "teller-menu-jumps";

    @Bean
    public Topology streamTopology(ObjectMapper objectMapper, RedisService redisService) {
        StreamsBuilder builder = new StreamsBuilder();

        // Menu Click Aggregator
        builder.stream(TOPIC_MENU_CLICKS, Consumed.with(Serdes.String(), Serdes.String()))
                .process(() -> new MenuClickAggregator(objectMapper, redisService));

        // Transaction Counter
        builder.stream(TOPIC_TRANSACTIONS, Consumed.with(Serdes.String(), Serdes.String()))
                .process(() -> new TransactionCounter(objectMapper, redisService));

        // Menu Jump Analyzer
        builder.stream(TOPIC_MENU_JUMPS, Consumed.with(Serdes.String(), Serdes.String()))
                .process(() -> new MenuJumpAnalyzer(objectMapper, redisService));

        Topology topology = builder.build();
        log.info("Stream topology built:\n{}", topology.describe());
        return topology;
    }

    @Bean
    public ApplicationRunner startStreams(KafkaStreamsConfiguration streamsConfig,
                                          Topology streamTopology) {
        return args -> {
            KafkaStreams streams = new KafkaStreams(streamTopology,
                    streamsConfig.asProperties());
            streams.setUncaughtExceptionHandler((thread, ex) -> {
                log.error("Kafka Streams uncaught exception in thread: {}", thread, ex);
            });
            streams.start();
            log.info("Kafka Streams started successfully");

            Runtime.getRuntime().addShutdownHook(new Thread(streams::close));
        };
    }
}
