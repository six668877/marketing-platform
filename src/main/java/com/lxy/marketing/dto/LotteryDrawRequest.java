package com.lxy.marketing.dto;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.util.StringUtils;

public class LotteryDrawRequest {
    private final String requestId;
    private final String userId;
    private final Long strategyId;

    // 严格区分 JSON 字符串和整数，避免小数被截断后抽到另一个策略。
    @JsonCreator
    public LotteryDrawRequest(@JsonProperty("requestId") JsonNode requestId,
                              @JsonProperty("userId") JsonNode userId,
                              @JsonProperty("strategyId") JsonNode strategyId) {
        this.requestId = requestId == null ? null : requestId.textValue();
        this.userId = userId == null ? null : userId.textValue();
        this.strategyId = strategyId != null && strategyId.isIntegralNumber() && strategyId.canConvertToLong()
                ? strategyId.longValue() : null;
    }

    public boolean hasValidIds() {
        return validTextId(requestId) && validTextId(userId) && strategyId != null && strategyId > 0;
    }

    private boolean validTextId(String id) {
        return StringUtils.hasText(id) && id.codePointCount(0, id.length()) <= 64;
    }

    public String getRequestId() {
        return requestId;
    }

    public String getUserId() {
        return userId;
    }

    public Long getStrategyId() {
        return strategyId;
    }
}
