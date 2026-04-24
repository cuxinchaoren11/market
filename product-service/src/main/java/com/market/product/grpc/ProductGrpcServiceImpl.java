package com.market.product.grpc;

import com.market.product.service.ProductService;
import com.market.product.entity.Product;
import com.market.proto.product.*;
import io.grpc.stub.StreamObserver;
import lombok.RequiredArgsConstructor;
import net.devh.boot.grpc.server.service.GrpcService;

@GrpcService
@RequiredArgsConstructor
public class ProductGrpcServiceImpl extends ProductGrpcServiceGrpc.ProductGrpcServiceImplBase {

    private final ProductService productService;

    @Override
    public void getProduct(GetProductRequest request, StreamObserver<ProductResponse> observer) {
        try {
            Product product = productService.getById(request.getProductId());
            ProductResponse response = ProductResponse.newBuilder()
                    .setId(product.getId())
                    .setName(product.getName())
                    .setPrice(product.getPrice().doubleValue())
                    .setStock(product.getStock())
                    .setStatus(product.getStatus())
                    .build();
            observer.onNext(response);
            observer.onCompleted();
        } catch (Exception e) {
            observer.onError(io.grpc.Status.NOT_FOUND
                    .withDescription(e.getMessage())
                    .asRuntimeException());
        }
    }

    @Override
    public void deductStock(DeductStockRequest request, StreamObserver<DeductStockResponse> observer) {
        boolean success = productService.deductStock(request.getProductId(), request.getQuantity());
        DeductStockResponse response = DeductStockResponse.newBuilder()
                .setSuccess(success)
                .setMessage(success ? "扣减成功" : "库存不足")
                .build();
        observer.onNext(response);
        observer.onCompleted();
    }
}
