package com.onetoall.common.exception;

/**
 * 浏览器断开 SSE 连接时抛出，用来中止生成，避免继续消耗模型调用。
 */
public class ClientGoneException extends RuntimeException {

    public ClientGoneException() {
        super("客户端已断开");
    }
}
