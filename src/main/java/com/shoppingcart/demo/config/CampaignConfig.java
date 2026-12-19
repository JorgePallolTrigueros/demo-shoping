package com.shoppingcart.demo.config;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;

import com.shoppingcart.demo.dto.CampaignResponseDto;
import com.shoppingcart.demo.service.campaign.CampaingApiService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

@Configuration
public class CampaignConfig {
    @Bean
    @Profile("!externo")
    CampaingApiService localCampaigns() {
        return userId -> List.of();
    }

    @Bean
    @Profile("externo")
    CampaingApiService remoteCampaigns(@Value("${campaign.url}") String url, @Value("${SERVICE_KEY}") String key) {
        var http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
        var factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(Duration.ofSeconds(4));
        var api = RestClient.builder().baseUrl(url).requestFactory(factory)
                .defaultHeader("X-Service-Key", key).build();
        var type = new ParameterizedTypeReference<List<CampaignResponseDto>>() {};
        return userId -> api.get().uri("/v1/notification/campaign/{userId}", userId).retrieve().body(type);
    }
}
