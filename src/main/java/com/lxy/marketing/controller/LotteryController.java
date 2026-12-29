package com.lxy.marketing.controller;

import com.lxy.marketing.service.LotteryService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.util.Collections;
import java.util.Map;

@RestController
@RequestMapping("/api/lottery/strategies")
public class LotteryController {
    private final LotteryService lotteryService;

    public LotteryController(LotteryService lotteryService) {
        this.lotteryService = lotteryService;
    }

    @GetMapping("/{strategyId}")
    public ResponseEntity<?> getStrategy(@PathVariable("strategyId") Long strategyId) {
        if (strategyId <= 0) {
            return invalidStrategyId();
        }
        return ResponseEntity.ok(lotteryService.queryStrategyWithPrizes(strategyId));
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<Map<String, String>> invalidStrategyId() {
        return ResponseEntity.badRequest().body(Collections.singletonMap("message", "策略 ID 必须为正整数"));
    }

    @ExceptionHandler(LotteryService.StrategyNotFoundException.class)
    public ResponseEntity<Map<String, String>> strategyNotFound() {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Collections.singletonMap("message", "策略不存在"));
    }

    @ExceptionHandler(LotteryService.StrategyDisabledException.class)
    public ResponseEntity<Map<String, String>> strategyDisabled() {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(Collections.singletonMap("message", "策略已关闭"));
    }
}
