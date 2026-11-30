package com.dhanprahari.history;

import com.datastax.oss.driver.api.core.CqlSession;
import com.dhanprahari.history.consumer.HistoryListener;
import com.dhanprahari.history.repository.TransactionHistoryRepository;
import java.time.ZoneId;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.json.JsonMapper;

@Configuration(proxyBeanMethods = false)
public class HistoryConfig {

    @Bean
    TransactionHistoryRepository transactionHistoryRepository(CqlSession session, JsonMapper mapper,
                                                              @Value("${history.zone}") ZoneId zone) {
        return new TransactionHistoryRepository(session, zone, mapper);
    }

    @Bean
    HistoryListener historyListener(TransactionHistoryRepository repository, JsonMapper mapper) {
        return new HistoryListener(repository, mapper);
    }
}
