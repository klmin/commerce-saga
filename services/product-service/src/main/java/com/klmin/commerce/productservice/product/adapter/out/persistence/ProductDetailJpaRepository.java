package com.klmin.commerce.productservice.product.adapter.out.persistence;

import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface ProductDetailJpaRepository extends JpaRepository<ProductDetailJpaEntity, UUID> {}
