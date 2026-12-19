package com.shoppingcart.demo.service.shoppingcart;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import java.util.*;

import com.shoppingcart.demo.dao.entity.*;
import com.shoppingcart.demo.dao.repository.InvoiceEntityRepository;
import com.shoppingcart.demo.dao.repository.ShoppingCartEntityRepository;
import com.shoppingcart.demo.exception.*;
import com.shoppingcart.demo.service.campaign.CampaingApiService;
import com.shoppingcart.demo.service.product.ProductService;
import org.springframework.context.ApplicationEventPublisher;
import com.shoppingcart.model.*;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional
public class ShoppingCartServiceJpaImpl implements ShoppingCartService {
    private static final BigDecimal IVA = new BigDecimal("0.21");
    private final ShoppingCartEntityRepository carts;
    private final InvoiceEntityRepository invoices;
    private final ProductService products;
    private final EntityManager manager;
    private final CampaingApiService campaigns;
    private final ApplicationEventPublisher events;

    @Override
    @Transactional(readOnly = true)
    public List<ShoppingCartItem> getAllShoppingCarts() {
        return carts.findAll().stream().map(this::read).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<ShoppingCartItem> getShoppingCartByUserId(String userId) {
        return carts.findById(userId).map(this::read);
    }

    private ShoppingCartItem read(ShoppingCartItemEntity cart) {
        var quantities = quantities(cart);
        return quote(cart.getId(), quantities, products.catalog(quantities.keySet(), false));
    }

    private static void add(Map<Long, BigDecimal> values, Long id, BigDecimal quantity) {
        if (id == null || id < 1 || quantity == null || quantity.signum() <= 0
                || quantity.compareTo(BigDecimal.valueOf(Integer.MAX_VALUE)) > 0
                || quantity.stripTrailingZeros().scale() > 0) {
            throw new ShoppingCartInvalidProductsException();
        }
        if (values.putIfAbsent(id, quantity.setScale(0)) != null) throw new DuplicatedProductIdsException();
    }

    private static Map<Long, BigDecimal> quantities(ShoppingCartItemEntity cart) {
        var values = new LinkedHashMap<Long, BigDecimal>();
        for (var item : cart.getProducts()) add(values, item.getProductId(), item.getQuantity());
        return values;
    }

    @Override
    public ShoppingCartItem saveShoppingCart(String userId, ShoppingCartItemRequest request) {
        if (userId == null || userId.isBlank() || request == null || request.getProducts() == null
                || request.getProducts().isEmpty() || request.getProducts().size() > 100) {
            throw new ShoppingCartInvalidProductsException();
        }
        var wanted = new LinkedHashMap<Long, BigDecimal>();
        for (var item : request.getProducts()) {
            if (item == null) throw new ShoppingCartInvalidProductsException();
            add(wanted, item.getId(), item.getQuantity());
        }

        var cart = carts.lockCart(userId).orElseGet(() -> {
            var created = new ShoppingCartItemEntity();
            created.setId(userId);
            // Si otra petición ha creado el carrito, no sobrescribirlo con una entidad vacía.
            manager.persist(created);
            manager.flush();
            return created;
        });
        var catalog = reserve(quantities(cart), wanted);
        cart.getProducts().clear();
        wanted.forEach((id, quantity) -> {
            var line = new ProductShoppingCartEntity();
            line.setShoppingCartEntity(cart);
            line.setProductId(id);
            line.setQuantity(quantity);
            cart.getProducts().add(line);
        });
        return quote(userId, wanted, catalog);
    }

    // Se bloquean a la vez los productos de ambas versiones, siempre en orden de ID.
    private Map<Long, ProductEntity> reserve(Map<Long, BigDecimal> old, Map<Long, BigDecimal> wanted) {
        var ids = new TreeSet<>(old.keySet());
        ids.addAll(wanted.keySet());
        var catalog = products.catalog(ids, true);
        for (Long id : ids) {
            var product = catalog.get(id);
            var remaining = product.getQuantity().add(old.getOrDefault(id, BigDecimal.ZERO))
                    .subtract(wanted.getOrDefault(id, BigDecimal.ZERO));
            if (remaining.signum() < 0) throw new InsufficientStockException();
            product.setQuantity(remaining);
        }
        return catalog;
    }

    @Override
    public boolean deleteShoppingCartByUserId(String userId) {
        var cart = carts.lockCart(userId);
        if (cart.isEmpty()) return false;
        reserve(quantities(cart.get()), Map.of());
        carts.delete(cart.get());
        return true;
    }

    private ShoppingCartItem quote(String userId, Map<Long, BigDecimal> wanted, Map<Long, ProductEntity> catalog) {
        var discounts = campaigns.discounts(userId);
        var lines = new ArrayList<Product>();
        BigDecimal subtotal = BigDecimal.ZERO;
        for (var entry : wanted.entrySet()) {
            var source = catalog.get(entry.getKey());
            var line = new Product();
            line.setId(source.getId());
            line.setName(source.getName());
            line.setCategory(source.getCategory());
            line.setDescription(source.getDescription());
            line.setGalleries(source.getGalleries());
            line.setQuantity(entry.getValue());
            line.setOriginalPrice(source.getPrice());
            var discount = discounts.getOrDefault(source.getId(), BigDecimal.ZERO);
            line.setPrice(money(source.getPrice().multiply(BigDecimal.ONE.subtract(discount))));
            line.setSubtotal(line.getPrice().multiply(entry.getValue()));
            subtotal = subtotal.add(line.getSubtotal());
            lines.add(line);
        }
        return new ShoppingCartItem().id(userId).products(lines).subtotal(subtotal);
    }

    private static BigDecimal money(BigDecimal value) {
        return value.setScale(2, RoundingMode.HALF_UP);
    }

    @Override
    public InvoiceShoppingCart buyShoppingCart(String userId) {
        var cart = carts.lockCart(userId).orElseThrow(ShoppingCartNotFoundException::new);
        var wanted = quantities(cart);
        if (wanted.isEmpty()) throw new ShoppingCartInvalidProductsException();
        var catalog = products.catalog(wanted.keySet(), true);
        // La reserva ya descontó las existencias. Comprar consume el carrito sin devolverlas.
        var order = quote(userId, wanted, catalog);
        var invoice = new InvoiceEntity();
        invoice.setId(UUID.randomUUID().toString());
        invoice.setDatetime(OffsetDateTime.now());
        invoice.setBusinessId("B11223344");
        invoice.setBusinessName("Temporal S.L.");
        invoice.setTaxDescription("IVA");
        invoice.setTax(IVA);
        invoice.setSubtotal(order.getSubtotal());
        invoice.setTotalTax(money(invoice.getSubtotal().multiply(IVA)));
        invoice.setTotal(invoice.getSubtotal().add(invoice.getTotalTax()));
        for (var item : order.getProducts()) {
            var line = new InvoiceProductEntity();
            line.setProductId(item.getId());
            line.setInvoiceEntity(invoice);
            line.setName(item.getName());
            line.setCategory(item.getCategory());
            line.setDescription(item.getDescription());
            line.setPrice(item.getPrice());
            line.setQuantity(item.getQuantity());
            line.setSubtotal(item.getSubtotal());
            invoice.getProducts().add(line);
        }
        invoices.saveAndFlush(invoice);
        carts.delete(cart);
        var receipt = new InvoiceShoppingCart().id(invoice.getId()).datetime(invoice.getDatetime())
                .businessId(invoice.getBusinessId()).businessName(invoice.getBusinessName())
                .taxDescription(invoice.getTaxDescription()).tax(IVA).totalTax(invoice.getTotalTax())
                .subtotal(invoice.getSubtotal()).total(invoice.getTotal()).products(order.getProducts());
        receipt.setEmail(userId);
        events.publishEvent(receipt);
        return receipt;
    }
}
