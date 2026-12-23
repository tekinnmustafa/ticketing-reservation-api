package com.example.ticketing.common.config;

import org.springframework.boot.transaction.autoconfigure.TransactionManagerCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;

@Configuration(proxyBeanMethods = false)
public class TransactionConfig {

    /**
     * A method that joins a running transaction cannot change its isolation level. By default Spring ignores the level
     * the method asks for; with this setting the call fails instead. Preventing overselling depends on READ_COMMITTED,
     * so that level must never get lost unnoticed.
     */
    @Bean
    public TransactionManagerCustomizer<AbstractPlatformTransactionManager> rejectMismatchingTransactions() {
        return transactionManager -> transactionManager.setValidateExistingTransaction(true);
    }
}
