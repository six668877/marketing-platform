package com.lxy.marketing.controller;

import com.lxy.marketing.dto.LotteryDrawRequest;
import com.lxy.marketing.dto.LotteryDrawResponse;
import com.lxy.marketing.entity.LotteryRecord;
import com.lxy.marketing.service.LotteryDrawService;
import com.lxy.marketing.service.LotteryService;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.jdbc.CannotGetJdbcConnectionException;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.transaction.TransactionException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.util.Collections;
import java.util.Map;

@RestController
@RequestMapping("/api/lottery")
public class LotteryController {
    private final LotteryService lotteryService;
    private final LotteryDrawService drawService;

    public LotteryController(LotteryService lotteryService, LotteryDrawService drawService) {
        this.lotteryService = lotteryService;
        this.drawService = drawService;
    }

    @PostMapping("/draw")
    public ResponseEntity<?> draw(@RequestBody LotteryDrawRequest request) {
        if (!request.hasValidIds()) {
            return invalidDrawRequest();
        }
        LotteryRecord record = drawService.draw(request.getRequestId(), request.getUserId(), request.getStrategyId());
        return ResponseEntity.ok(new LotteryDrawResponse(record));
    }

    @GetMapping("/strategies/{strategyId}")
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

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<Map<String, String>> invalidDrawRequest() {
        return ResponseEntity.badRequest().body(Collections.singletonMap("message",
                "requestId 和 userId 必须为非空字符串且不超过 64 个字符，strategyId 必须为正整数"));
    }

    @ExceptionHandler(LotteryDrawService.RequestConflictException.class)
    public ResponseEntity<Map<String, String>> requestConflict() {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(Collections.singletonMap("message", "请求号已被其他用户或策略使用"));
    }

    @ExceptionHandler({TransientDataAccessException.class, CannotGetJdbcConnectionException.class,
            CannotCreateTransactionException.class})
    public ResponseEntity<Map<String, String>> temporarilyUnavailable() {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(Collections.singletonMap("message", "服务暂时不可用，请稍后使用原请求号重试"));
    }

    @ExceptionHandler({DataAccessException.class, TransactionException.class, IllegalStateException.class,
            IllegalArgumentException.class})
    public ResponseEntity<Map<String, String>> internalError() {
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(Collections.singletonMap("message", "抽奖服务内部错误"));
    }
}
