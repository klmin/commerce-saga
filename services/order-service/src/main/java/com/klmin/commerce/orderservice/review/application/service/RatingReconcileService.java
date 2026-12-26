package com.klmin.commerce.orderservice.review.application.service;

import com.klmin.commerce.orderservice.review.application.port.in.ReconcileRatingsUseCase;
import com.klmin.commerce.orderservice.review.application.port.out.ProductRatingPort;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** 상품마다 트랜잭션을 나눠, 여러 상품을 잠근 채 회원의 리뷰 쓰기를 기다리게 하거나 서로 엇갈려 잠그지 않는다 */
@Service
class RatingReconcileService implements ReconcileRatingsUseCase {

    private final ProductRatingPort ratings;
    private final RatingPublisher publisher;
    private final TransactionTemplate transaction;
    private final int batchSize;

    RatingReconcileService(
            ProductRatingPort ratings,
            RatingPublisher publisher,
            TransactionTemplate transaction,
            @Value("${review.rating.reconcile.batch-size:500}") int batchSize) {
        this.ratings = ratings;
        this.publisher = publisher;
        this.transaction = transaction;
        this.batchSize = batchSize;
    }

    @Override
    public int reconcile() {
        int announced = 0;
        for (UUID productId : ratings.findOutdated(batchSize)) {
            if (Boolean.TRUE.equals(transaction.execute(status -> publisher.publishIfChanged(productId)))) {
                announced++;
            }
        }
        return announced;
    }
}
