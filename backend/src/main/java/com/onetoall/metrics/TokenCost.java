package com.onetoall.metrics;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * token 成本的唯一公式：看板与讨论计费共用，避免两个地方算出不同金额。
 */
public final class TokenCost {

    private static final BigDecimal PER_THOUSAND = BigDecimal.valueOf(1000);

    private TokenCost() {
    }

    public static BigDecimal estimate(BigDecimal inputPricePer1k, BigDecimal outputPricePer1k,
                                      long promptTokens, long completionTokens) {
        BigDecimal input = inputPricePer1k == null ? BigDecimal.ZERO : inputPricePer1k;
        BigDecimal output = outputPricePer1k == null ? BigDecimal.ZERO : outputPricePer1k;
        BigDecimal prompt = BigDecimal.valueOf(promptTokens)
                .divide(PER_THOUSAND, 6, RoundingMode.HALF_UP).multiply(input);
        BigDecimal completion = BigDecimal.valueOf(completionTokens)
                .divide(PER_THOUSAND, 6, RoundingMode.HALF_UP).multiply(output);
        return prompt.add(completion).setScale(6, RoundingMode.HALF_UP);
    }
}
