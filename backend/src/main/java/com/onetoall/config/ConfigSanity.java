package com.onetoall.config;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.stereotype.Component;

/**
 * 关键配置启动自检：嵌套配置没绑定成功时直接失败，不要等任务跑到一半才空指针。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ConfigSanity implements InitializingBean {

    private final AppProperties properties;

    @Override
    public void afterPropertiesSet() {
        AppProperties.Edit edit = properties.edit();
        if (edit == null) {
            throw new IllegalStateException("app.edit 配置缺失，检查 application.yml 的缩进与字段名");
        }
        if (edit.maxSteps() <= 0 || edit.maxSeconds() <= 0
                || edit.maxReadChars() <= 0 || edit.maxWriteChars() <= 0
                || edit.maxObservationChars() <= 0 || edit.maxTranscriptChars() <= 0) {
            throw new IllegalStateException("app.edit 的步数、时长或读写上限必须大于 0");
        }
        if (properties.ai() == null || properties.ai().models() == null
                || properties.ai().models().isEmpty()) {
            throw new IllegalStateException("app.ai.models 不能为空");
        }
        if (properties.discuss() == null || properties.discuss().historyLimit() <= 0) {
            throw new IllegalStateException("app.discuss.history-limit 必须大于 0");
        }
        AppProperties.Vue vue = properties.vue();
        if (vue == null) {
            throw new IllegalStateException("app.vue 配置缺失，检查 application.yml 的缩进与字段名");
        }
        if (vue.generationSteps() <= 0 || vue.generationSeconds() <= 0
                || vue.repairSteps() <= 0 || vue.repairSeconds() <= 0) {
            throw new IllegalStateException("app.vue 的生成与修复步数、时长必须大于 0");
        }
        log.info("config sanity ok: edit {} steps / {}s, vue generate {} / {}s, repair {} / {}s,"
                        + " read {} chars, history {}",
                edit.maxSteps(), edit.maxSeconds(), vue.generationSteps(),
                vue.generationSeconds(), vue.repairSteps(), vue.repairSeconds(),
                edit.maxReadChars(), properties.discuss().historyLimit());
    }
}
