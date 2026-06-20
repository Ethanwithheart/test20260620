package com.bank.teller.collector.config;

import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;

import java.util.List;

@Configuration
public class KafkaConfig {

    public static final String TOPIC_MENU_CLICKS = "teller-menu-clicks";
    public static final String TOPIC_TRANSACTIONS = "teller-transactions";
    public static final String TOPIC_MENU_JUMPS = "teller-menu-jumps";

    @Bean
    public List<NewTopic> tellerTopics() {
        int partitions = 8;
        short replication = 1;
        return List.of(
                TopicBuilder.name(TOPIC_MENU_CLICKS)
                        .partitions(partitions)
                        .replicas(replication)
                        .build(),
                TopicBuilder.name(TOPIC_TRANSACTIONS)
                        .partitions(partitions)
                        .replicas(replication)
                        .build(),
                TopicBuilder.name(TOPIC_MENU_JUMPS)
                        .partitions(partitions)
                        .replicas(replication)
                        .build()
        );
    }
}
