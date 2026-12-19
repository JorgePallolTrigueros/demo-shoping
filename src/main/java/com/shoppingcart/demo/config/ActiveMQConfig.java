package com.shoppingcart.demo.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.shoppingcart.model.InvoiceShoppingCart;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.jms.JmsException;
import org.springframework.jms.core.JmsTemplate;
import org.springframework.jms.support.converter.MappingJackson2MessageConverter;
import org.springframework.jms.support.converter.MessageType;
import org.springframework.transaction.event.TransactionalEventListener;

@Slf4j
@Configuration
@Profile("externo")
public class ActiveMQConfig {
    @Bean
    MappingJackson2MessageConverter invoiceConverter(ObjectMapper mapper) {
        var converter = new MappingJackson2MessageConverter();
        converter.setObjectMapper(mapper);
        converter.setTargetType(MessageType.TEXT);
        converter.setTypeIdPropertyName("_type");
        return converter;
    }

    @Bean
    InvoiceSender invoiceSender(JmsTemplate jms, @Value("${active-mq.queue}") String queue) {
        return new InvoiceSender(jms, queue);
    }

    record InvoiceSender(JmsTemplate jms, String queue) {
        // Spring ejecuta este método solo después de confirmar la compra en la base de datos.
        @TransactionalEventListener
        public void send(InvoiceShoppingCart invoice) {
            try {
                jms.convertAndSend(queue, invoice);
            } catch (JmsException ex) {
                log.warn("Factura {} guardada, pero la notificación quedó sin enviar.", invoice.getId());
            }
        }
    }
}
