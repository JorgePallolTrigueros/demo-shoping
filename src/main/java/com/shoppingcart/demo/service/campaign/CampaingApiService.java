package com.shoppingcart.demo.service.campaign;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

import com.shoppingcart.demo.dto.CampaignResponseDto;
import org.springframework.web.client.RestClientException;

@FunctionalInterface
public interface CampaingApiService {
    List<CampaignResponseDto> getCampaignByUserId(String userId);

    default Map<Long, BigDecimal> discounts(String userId) {
        var result = new HashMap<Long, BigDecimal>();
        var campaigns = getCampaignByUserId(userId);
        if (campaigns == null) throw new RestClientException("Sin respuesta de campañas");
        for (var campaign : campaigns) {
            if (campaign == null || !campaign.isEnabled()) continue;
            var rate = campaign.getDiscount();
            if (rate == null || rate.signum() < 0 || rate.compareTo(BigDecimal.ONE) > 0
                    || campaign.getProducts() == null) {
                throw new RestClientException("Campaña no válida");
            }
            for (Long id : new HashSet<>(campaign.getProducts())) {
                result.merge(id, rate, (a, b) -> a.add(b).min(BigDecimal.ONE));
            }
        }
        return result;
    }
}
