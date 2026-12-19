package com.shoppingcart.demo.dao.repository;

import com.shoppingcart.demo.dao.entity.ProductShoppingCartEntity;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ProductShoppingCartRepository extends JpaRepository<ProductShoppingCartEntity, Long> {}
