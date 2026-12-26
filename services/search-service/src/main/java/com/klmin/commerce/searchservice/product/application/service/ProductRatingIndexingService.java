package com.klmin.commerce.searchservice.product.application.service;

import com.klmin.commerce.searchservice.product.application.port.in.ApplyProductRatingCommand;
import com.klmin.commerce.searchservice.product.application.port.in.ApplyProductRatingUseCase;
import com.klmin.commerce.searchservice.product.application.port.out.ProductRatingIndexPort;
import com.klmin.commerce.searchservice.product.domain.RatingScore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/** 평점 합계 → 검색 색인 (ADR 0054). 멱등·순서는 문서의 rating_version 이 맡는다(search 는 DB 가 없다, ADR 0010) */
@Service
class ProductRatingIndexingService implements ApplyProductRatingUseCase {

    private static final Logger log = LoggerFactory.getLogger(ProductRatingIndexingService.class);

    private final ProductRatingIndexPort indexPort;

    ProductRatingIndexingService(ProductRatingIndexPort indexPort) {
        this.indexPort = indexPort;
    }

    @Override
    public boolean apply(ApplyProductRatingCommand command) {
        boolean saved = indexPort.saveRating(
                command.productId(),
                RatingScore.of(command.ratings(), command.ratingSum()),
                command.reviews(),
                command.version());
        if (!saved) {
            log.info("같은·옛 평점 버전이라 건너뜀 (productId={}, version={})", command.productId(), command.version());
        }
        return saved;
    }
}
