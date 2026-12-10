package com.onetoall.quota.dto;

/**
 * @param dailyUsed 当日已用次数，日期跨天后算 0
 */
public record QuotaVO(long balance, int dailyLimit, int dailyUsed, int tokensPerPoint,
                      int generateReserve, int editReserve, int experienceBalance) {
}
