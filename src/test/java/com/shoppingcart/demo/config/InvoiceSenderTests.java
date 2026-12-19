package com.shoppingcart.demo.config;

import com.shoppingcart.model.InvoiceShoppingCart;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jms.core.JmsTemplate;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.TransactionTemplate;

import static org.mockito.Mockito.*;

@SpringJUnitConfig(InvoiceSenderTests.LocalConfig.class)
class InvoiceSenderTests {
    @Configuration
    @EnableTransactionManagement
    static class LocalConfig {
        @Bean
        JmsTemplate jms() {
            return mock(JmsTemplate.class);
        }

        @Bean
        ActiveMQConfig.InvoiceSender sender(JmsTemplate jms) {
            return new ActiveMQConfig().invoiceSender(jms, "demo.queue");
        }

        @Bean
        DataSourceTransactionManager transactions() {
            return new DataSourceTransactionManager(new DriverManagerDataSource("jdbc:h2:mem:events"));
        }
    }

    @Test
    void soloSeEnviaUnaFacturaConfirmada(@Autowired DataSourceTransactionManager manager,
            @Autowired ApplicationEventPublisher events, @Autowired JmsTemplate jms) {
        var transaction = new TransactionTemplate(manager);
        var invoice = new InvoiceShoppingCart().id("pedido-de-prueba");
        transaction.executeWithoutResult(status -> {
            events.publishEvent(invoice);
            status.setRollbackOnly();
        });
        verify(jms, never()).convertAndSend("demo.queue", invoice);
        transaction.executeWithoutResult(status -> {
            events.publishEvent(invoice);
            verify(jms, never()).convertAndSend("demo.queue", invoice);
        });
        verify(jms).convertAndSend("demo.queue", invoice);
    }
}
