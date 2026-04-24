package com.market.product.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.market.common.constant.RedisKeyConstants;
import com.market.common.exception.BizException;
import com.market.common.exception.ErrorCode;
import com.market.product.entity.Product;
import com.market.product.mapper.ProductMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.List;

@Service
@RequiredArgsConstructor
public class ProductService {

    private final ProductMapper productMapper;
    private final StringRedisTemplate redisTemplate;

    public List<Product> listOnSale() {
        return productMapper.selectList(
                new LambdaQueryWrapper<Product>().eq(Product::getStatus, 1));
    }

    public Product getById(Long productId) {
        String key = RedisKeyConstants.product(productId);
        // 简单缓存：此处存 JSON 字符串，生产可用 Jackson 序列化
        Product product = productMapper.selectById(productId);
        if (product == null) {
            throw new BizException(ErrorCode.PRODUCT_NOT_EXIST);
        }
        if (product.getStatus() != 1) {
            throw new BizException(ErrorCode.PRODUCT_OFFLINE);
        }
        return product;
    }

    public boolean deductStock(Long productId, int quantity) {
        int rows = productMapper.deductStock(productId, quantity);
        return rows > 0;
    }
}
