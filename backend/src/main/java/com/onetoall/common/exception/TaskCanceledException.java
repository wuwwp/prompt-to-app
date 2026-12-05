package com.onetoall.common.exception;

/**
 * 用户取消进行中的任务：执行方在检查点抛出，不算失败，不写版本，配额全额退还。
 */
public class TaskCanceledException extends RuntimeException {

    public TaskCanceledException() {
        super("任务已取消");
    }
}
