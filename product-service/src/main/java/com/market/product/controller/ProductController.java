package com.market.product.controller;

import com.market.common.response.Result;
import com.market.product.entity.Product;
import com.market.product.service.ProductService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/product")
@RequiredArgsConstructor
public class ProductController {

    private final ProductService productService;

    @GetMapping("/list")
    public Result<List<Product>> list() {
        return Result.ok(productService.listOnSale());
    }

    @GetMapping("/detail/{productId}")
    public Result<Product> detail(@PathVariable Long productId) {
        return Result.ok(productService.getById(productId));
    }
}
