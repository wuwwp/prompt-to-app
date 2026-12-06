package com.onetoall.ratelimit;

/**
 * 滑动窗口内请求次数超限。retryAfterSeconds 是窗口里最早一次请求过期所需的秒数。
 */
public class RateLimitExceededException extends RuntimeException {

    private final String group;
    private final long retryAfterSeconds;

    public RateLimitExceededException(String group, long retryAfterSeconds) {
        super("操作太频繁，请 " + retryAfterSeconds + " 秒后再试");
        this.group = group;
        this.retryAfterSeconds = retryAfterSeconds;
    }

    public String getGroup() {
        return group;
    }

    public long getRetryAfterSeconds() {
        return retryAfterSeconds;
    }
}
